import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';
import ws from 'k6/ws';
import { adminToken, customerToken } from './lib/auth.js';
import { ADMIN_ORIGIN, BASE_URL, MENU_IDS, MENU_PRICE, STORE_ID, USER_COUNT, WS_URL } from './lib/config.js';
import {
    acceptOrder,
    addCartItem,
    clearCart,
    createOrder,
    getMenuDetail,
    getMenuGroups,
    getOrdersByStatus,
} from './lib/api.js';

// 주문 흐름 부하 테스트: 고객(메뉴 조회, 장바구니 → 주문)과 관리자(웹소켓 알림, 주문 조회·수락)를 동시에 실행
// 실행: k6 run -e PROFILE=load1 loadtest/k6/order-flow.js
//   PROFILE: load1(주문 1건/s), load2(주문 5건/s), stress(한계점 탐색)
//   DURATION: load1·load2의 측정 시간 (기본 5m, 스크립트 확인용으로 30s 등)
// 이전 실행 데이터가 남아 있으면 결과가 섞이므로, Redis 초기화와 앱 재시작 후 실행

const PROFILE = __ENV.PROFILE || 'load1';
const DURATION = __ENV.DURATION || '5m';
const BROWSE_PER_ORDER = 20; // 가정: 주문 1건당 메뉴 조회 20건
const WARMUP = '30s';
const STRESS_TARGETS = [1, 2, 5, 10, 20, 30];
const STRESS_RAMP_SECONDS = 30;
const STRESS_HOLD_SECONDS = 120;
const ADMIN_POLL_INTERVAL = '5s';
const READY_TIMEOUT_SECONDS = 180;

const orderJourney = new Trend('order_journey_duration', true);
const ordersCreated = new Counter('orders_created');
const newOrderNotifications = new Counter('new_order_notifications');
const statusNotifications = new Counter('status_notifications');
const stompErrors = new Counter('stomp_errors');

function toSeconds(duration) {
    const matched = /^(\d+)(s|m)$/.exec(duration);
    if (!matched) {
        throw new Error(`DURATION 형식이 올바르지 않습니다: ${duration} (예: 30s, 5m)`);
    }
    return Number(matched[1]) * (matched[2] === 'm' ? 60 : 1);
}

function mainSeconds() {
    if (PROFILE === 'stress') {
        return STRESS_TARGETS.length * (STRESS_RAMP_SECONDS + STRESS_HOLD_SECONDS);
    }
    return toSeconds(DURATION);
}

// 워밍업부터 본 측정 끝까지의 전체 시간
const TOTAL_SECONDS = toSeconds(WARMUP) + mainSeconds();

function constantScenario(execName, rate, duration, startTime) {
    return {
        executor: 'constant-arrival-rate',
        exec: execName,
        rate: rate,
        timeUnit: '1s',
        duration: duration,
        startTime: startTime,
        preAllocatedVUs: Math.max(10, rate * 2),
        maxVUs: Math.max(50, rate * 10),
    };
}

function rampingScenario(execName, targets, startTime) {
    const stages = [];
    for (const target of targets) {
        stages.push({ target: target, duration: `${STRESS_RAMP_SECONDS}s` }); // 다음 단계로 올라가는 구간
        stages.push({ target: target, duration: `${STRESS_HOLD_SECONDS}s` }); // 유지 구간
    }
    const max = targets[targets.length - 1];
    return {
        executor: 'ramping-arrival-rate',
        exec: execName,
        startRate: targets[0],
        timeUnit: '1s',
        startTime: startTime,
        preAllocatedVUs: Math.max(10, max * 2),
        maxVUs: Math.max(50, max * 10),
        stages: stages,
    };
}

function adminScenarios() {
    return {
        // 관리자 화면 1개가 테스트 내내 웹소켓 연결을 유지
        admin_socket: {
            executor: 'per-vu-iterations',
            exec: 'adminSocket',
            vus: 1,
            iterations: 1,
            startTime: '0s',
            maxDuration: `${TOTAL_SECONDS + 30}s`,
        },
        // 5초마다 대기 주문을 조회해 모두 수락, 수락이 겹치지 않게 VU는 1개만 사용
        admin_poll: {
            executor: 'constant-arrival-rate',
            exec: 'adminAccept',
            rate: 1,
            timeUnit: ADMIN_POLL_INTERVAL,
            duration: `${TOTAL_SECONDS}s`,
            startTime: '0s',
            preAllocatedVUs: 1,
            maxVUs: 1,
        },
    };
}

function buildScenarios() {
    const scenarios = {
        warmup_order: constantScenario('order', 1, WARMUP, '0s'),
        warmup_browse: constantScenario('browse', BROWSE_PER_ORDER, WARMUP, '0s'),
        ...adminScenarios(),
    };

    if (PROFILE === 'load1' || PROFILE === 'load2') {
        const orderRate = PROFILE === 'load1' ? 1 : 5;
        scenarios.order = constantScenario('order', orderRate, DURATION, WARMUP);
        scenarios.browse = constantScenario('browse', orderRate * BROWSE_PER_ORDER, DURATION, WARMUP);
    } else if (PROFILE === 'stress') {
        scenarios.order = rampingScenario('order', STRESS_TARGETS, WARMUP);
        scenarios.browse = rampingScenario(
            'browse',
            STRESS_TARGETS.map((target) => target * BROWSE_PER_ORDER),
            WARMUP
        );
    } else {
        throw new Error(`알 수 없는 PROFILE: ${PROFILE}`);
    }
    return scenarios;
}

export const options = {
    // 앱이 켜지고 시드 데이터가 들어갈 때까지 기다리는 시간을 포함
    setupTimeout: `${READY_TIMEOUT_SECONDS + 10}s`,
    scenarios: buildScenarios(),
    // 고객 흐름은 워밍업을 제외한 본 측정(order, browse)만 판정
    thresholds: {
        'http_req_duration{scenario:browse}': ['p(95)<500'],
        'http_req_duration{scenario:order,name:POST /v1/cart}': ['p(95)<500'],
        'http_req_duration{scenario:order,name:POST /v1/orders}': ['p(95)<1000'],
        'http_req_duration{scenario:admin_poll,name:GET /v1/orders/{storeId}/orders}': ['p(95)<500'],
        'http_req_duration{scenario:admin_poll,name:PATCH /v1/orders/{orderId}/accept}': ['p(95)<500'],
        'http_req_failed{scenario:browse}': ['rate<0.01'],
        'http_req_failed{scenario:order}': ['rate<0.01'],
        'http_req_failed{scenario:admin_poll}': ['rate<0.01'],
        'order_journey_duration{scenario:order}': ['p(95)<2000'],
        stomp_errors: ['count==0'],
        // 연결·구독에 실패했거나 알림을 하나도 받지 못하면 실패로 판정
        'checks{check:웹소켓 연결 101}': ['rate==1'],
        'checks{check:STOMP 구독 성공}': ['rate==1'],
        new_order_notifications: ['count>0'],
    },
    summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

// 메뉴 조회는 Redis 캐시로 응답할 수 있어 시드 준비 여부를 알 수 없음
// 장바구니 조회는 DB의 사용자가 있어야 200이 되고, 시드는 한 트랜잭션이라 사용자가 보이면 모두 준비된 상태
export function setup() {
    const token = customerToken(1);
    for (let i = 0; i < READY_TIMEOUT_SECONDS; i++) {
        const res = http.get(`${BASE_URL}/v1/cart`, {
            headers: { Authorization: `Bearer ${token}` },
            tags: { name: 'setup ready' },
            responseCallback: http.expectedStatuses({ min: 200, max: 599 }),
        });
        if (res.status === 200) {
            console.log(`시드 데이터 준비 완료 (${i}초 대기)`);
            return;
        }
        sleep(1);
    }
    throw new Error(`시드 데이터가 ${READY_TIMEOUT_SECONDS}초 안에 준비되지 않았습니다.`);
}

// VU는 한 번에 하나의 반복만 실행하므로, VU 번호로 사용자를 고정하면
// 동시에 진행 중인 주문 여정이 같은 사용자의 장바구니를 쓰지 않음
function orderUserIndex() {
    const vuId = exec.vu.idInTest;
    if (vuId > USER_COUNT) {
        throw new Error(`VU 번호(${vuId})가 시드 사용자 수(${USER_COUNT})보다 큽니다.`);
    }
    return vuId;
}

export function order() {
    const userIndex = orderUserIndex();
    const token = customerToken(userIndex);
    const menuId = MENU_IDS[userIndex % MENU_IDS.length];
    const quantity = 1 + (userIndex % 2); // 1개·2개 주문을 섞어 금액이 달라지게 함

    const started = Date.now();
    clearCart(token);
    const cart = addCartItem(token, menuId, quantity);
    if (cart.status !== 200) {
        return;
    }
    const res = createOrder(token, MENU_PRICE * quantity);
    if (res.status === 200) {
        ordersCreated.add(1);
        orderJourney.add(Date.now() - started);
    }
}

// 메뉴 조회는 장바구니를 쓰지 않으므로 사용자가 겹쳐도 됨
export function browse() {
    const iteration = exec.scenario.iterationInTest;
    const token = customerToken((iteration % USER_COUNT) + 1);
    if (iteration % 2 === 0) {
        getMenuGroups(token);
    } else {
        getMenuDetail(token, MENU_IDS[iteration % MENU_IDS.length]);
    }
}

export function adminAccept() {
    const token = adminToken();
    const res = getOrdersByStatus(token, 'PENDING');
    if (res.status !== 200) {
        return;
    }
    const orders = res.json('data') || [];
    for (const pending of orders) {
        acceptOrder(token, pending.orderId);
    }
}

function stompFrame(command, headers) {
    const lines = [command];
    for (const [key, value] of Object.entries(headers)) {
        lines.push(`${key}:${value}`);
    }
    return `${lines.join('\n')}\n\n\0`;
}

function stompBody(frame) {
    return frame.substring(frame.indexOf('\n\n') + 2).replace(/\0\s*$/, '');
}

export function adminSocket() {
    const token = adminToken();
    let subscribed = false;

    const res = ws.connect(`${WS_URL}/ws`, { headers: { Origin: ADMIN_ORIGIN } }, function (socket) {
        socket.on('open', function () {
            socket.send(
                stompFrame('CONNECT', {
                    'accept-version': '1.2',
                    host: 'localhost',
                    Authorization: `Bearer ${token}`,
                    'heart-beat': '0,0',
                })
            );
        });

        socket.on('message', function (frame) {
            const command = frame.split('\n')[0];
            if (command === 'CONNECTED') {
                socket.send(stompFrame('SUBSCRIBE', { id: 'sub-0', destination: `/topic/store/${STORE_ID}` }));
                subscribed = true;
                return;
            }
            if (command === 'ERROR') {
                stompErrors.add(1);
                console.error(`STOMP 오류: ${frame}`);
                return;
            }
            if (command === 'MESSAGE') {
                const status = JSON.parse(stompBody(frame)).status;
                if (status === 'PENDING') {
                    newOrderNotifications.add(1);
                } else {
                    statusNotifications.add(1);
                }
            }
        });

        socket.on('error', function (e) {
            stompErrors.add(1);
            console.error(`웹소켓 오류: ${e.error()}`);
        });

        // 본 측정이 끝나고 마지막 알림까지 받도록 5초 더 유지
        socket.setTimeout(function () {
            socket.close();
        }, (TOTAL_SECONDS + 5) * 1000);
    });

    check(res, { '웹소켓 연결 101': (r) => r && r.status === 101 });
    check(subscribed, { 'STOMP 구독 성공': (value) => value === true });
}