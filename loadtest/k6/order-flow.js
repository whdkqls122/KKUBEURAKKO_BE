import exec from 'k6/execution';
import { Trend } from 'k6/metrics';
import { customerToken } from './lib/auth.js';
import { MENU_IDS, MENU_PRICE } from './lib/config.js';
import { addCartItem, clearCart, createOrder, getMenuDetail, getMenuGroups } from './lib/api.js';

// 고객 주문 여정 부하 테스트
// 실행: k6 run -e PROFILE=load1 loadtest/k6/customer-order.js
//   PROFILE: load1(주문 1건/s), load2(주문 5건/s), stress(한계점 탐색)
//   DURATION: load1·load2의 측정 시간 (기본 5m, 스크립트 확인용으로 30s 등)

const PROFILE = __ENV.PROFILE || 'load1';
const DURATION = __ENV.DURATION || '5m';
const BROWSE_PER_ORDER = 20; // 가정: 주문 1건당 메뉴 조회 20건
const WARMUP = '30s';

// 워밍업은 901~1000번, 본 측정은 1~900번 사용자를 사용해 장바구니가 겹치지 않게 함
const MAIN_USERS = { offset: 0, range: 900 };
const WARMUP_USERS = { offset: 900, range: 100 };

const orderJourney = new Trend('order_journey_duration', true);

function constantScenario(execName, rate, duration, startTime, users) {
    return {
        executor: 'constant-arrival-rate',
        exec: execName,
        rate: rate,
        timeUnit: '1s',
        duration: duration,
        startTime: startTime,
        preAllocatedVUs: Math.max(10, rate * 2),
        maxVUs: Math.max(50, rate * 10),
        env: { USER_OFFSET: String(users.offset), USER_RANGE: String(users.range) },
    };
}

function rampingScenario(execName, targets, stageDuration, startTime, users) {
    const stages = [];
    for (const target of targets) {
        stages.push({ target: target, duration: '30s' }); // 다음 단계로 올라가는 구간
        stages.push({ target: target, duration: stageDuration }); // 유지 구간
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
        env: { USER_OFFSET: String(users.offset), USER_RANGE: String(users.range) },
    };
}

function buildScenarios() {
    const scenarios = {
        warmup_order: constantScenario('order', 1, WARMUP, '0s', WARMUP_USERS),
        warmup_browse: constantScenario('browse', BROWSE_PER_ORDER, WARMUP, '0s', WARMUP_USERS),
    };

    if (PROFILE === 'load1' || PROFILE === 'load2') {
        const orderRate = PROFILE === 'load1' ? 1 : 5;
        scenarios.order = constantScenario('order', orderRate, DURATION, WARMUP, MAIN_USERS);
        scenarios.browse = constantScenario('browse', orderRate * BROWSE_PER_ORDER, DURATION, WARMUP, MAIN_USERS);
    } else if (PROFILE === 'stress') {
        const orderTargets = [1, 2, 5, 10, 20, 30];
        scenarios.order = rampingScenario('order', orderTargets, '2m', WARMUP, MAIN_USERS);
        scenarios.browse = rampingScenario(
            'browse',
            orderTargets.map((t) => t * BROWSE_PER_ORDER),
            '2m',
            WARMUP,
            MAIN_USERS
        );
    } else {
        throw new Error(`알 수 없는 PROFILE: ${PROFILE}`);
    }
    return scenarios;
}

export const options = {
    scenarios: buildScenarios(),
    // 워밍업 구간은 판정에서 제외하고 본 측정(order, browse)만 판정
    thresholds: {
        'http_req_duration{scenario:browse}': ['p(95)<500'],
        'http_req_duration{scenario:order,name:POST /v1/cart}': ['p(95)<500'],
        'http_req_duration{scenario:order,name:POST /v1/orders}': ['p(95)<1000'],
        'http_req_failed{scenario:browse}': ['rate<0.01'],
        'http_req_failed{scenario:order}': ['rate<0.01'],
        'order_journey_duration{scenario:order}': ['p(95)<2000'],
    },
    summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

function pickUserIndex() {
    const offset = Number(__ENV.USER_OFFSET);
    const range = Number(__ENV.USER_RANGE);
    return offset + (exec.scenario.iterationInTest % range) + 1;
}

export function order() {
    const userIndex = pickUserIndex();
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
        orderJourney.add(Date.now() - started);
    }
}

export function browse() {
    const iteration = exec.scenario.iterationInTest;
    const token = customerToken(pickUserIndex());
    if (iteration % 2 === 0) {
        getMenuGroups(token);
    } else {
        getMenuDetail(token, MENU_IDS[iteration % MENU_IDS.length]);
    }
}