import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';
import { customerToken } from './lib/auth.js';
import { BASE_URL, COUPON_ID, MENU_IDS, MENU_PRICE } from './lib/config.js';
import { addCartItem, clearCart, paymentId } from './lib/api.js';

// 정합성 테스트: 같은 사용자가 같은 요청을 동시에 보냈을 때 한 번만 처리되는지 확인
// 실행: k6 run -e TARGET=coupon loadtest/k6/consistency.js
//   TARGET: coupon(같은 쿠폰 동시 발급), payment(같은 결제 ID로 동시 주문), cart(서로 다른 사용자의 장바구니 동시 담기)
//   USERS: 동시에 시작하는 사용자 수 (기본 100)
//   CONCURRENCY: 사용자 1명이 동시에 보내는 같은 요청 수 (기본 5, cart는 사용하지 않음)
// 이전 실행 데이터가 남아 있으면 결과가 섞이므로, Redis 초기화와 앱 재시작 후 실행

const TARGET = __ENV.TARGET || 'coupon';
const USERS = Number(__ENV.USERS || 100);
const CONCURRENCY = Number(__ENV.CONCURRENCY || 5);
const READY_TIMEOUT_SECONDS = 180;

// 시나리오마다 다른 사용자 번호를 사용해 서로 겹치지 않게 함
const USER_OFFSETS = { coupon: 0, cart: 300, payment: 500 };
if (!(TARGET in USER_OFFSETS)) {
    throw new Error(`알 수 없는 TARGET: ${TARGET} (coupon, payment, cart)`);
}
const USER_OFFSET = USER_OFFSETS[TARGET];

const success = new Counter('consistency_success');
const rejected = new Counter('consistency_rejected');
const serverErrors = new Counter('server_errors');
const duplicateUsers = new Counter('duplicate_users');
const checkedUsers = new Counter('checked_users');

export const options = {
    // 앱이 켜지고 시드 데이터가 들어갈 때까지 기다리는 시간과 장바구니 준비 시간을 포함
    setupTimeout: `${READY_TIMEOUT_SECONDS + 120}s`,
    scenarios: {
        [TARGET]: {
            executor: 'per-vu-iterations',
            exec: TARGET,
            vus: USERS,
            iterations: 1,
            maxDuration: '2m',
        },
    },
    // 사용자 1명의 요청이 실제로 동시에 나가도록 전체·호스트당 동시 요청 수를 맞춤 (k6 batch 기본값은 20)
    batch: CONCURRENCY,
    batchPerHost: CONCURRENCY,
    thresholds: {
        duplicate_users: ['count==0'],
        server_errors: ['count==0'],
        // 성공 0건(전부 거절)도 실패로 판정
        'checks{consistency:once}': ['rate==1'],
        // 중단된 사용자 없이 지정한 사용자 모두 검사했는지 확인
        checked_users: [`count==${USERS}`],
    },
};

// 메뉴 조회는 Redis 캐시로 응답할 수 있어 시드 준비 여부를 알 수 없음
// 장바구니 조회는 DB의 사용자가 있어야 200이 되고, 시드는 한 트랜잭션이라 사용자가 보이면 모두 준비된 상태
function waitForSeed() {
    const token = customerToken(USER_OFFSET + 1);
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

// 결제 테스트는 주문 동시 요청만 보기 위해 장바구니를 미리 한 명씩 채워 둠
function prepareCarts() {
    for (let vu = 1; vu <= USERS; vu++) {
        const token = customerToken(USER_OFFSET + vu);
        clearCart(token);
        const res = addCartItem(token, MENU_IDS[0], 1);
        if (res.status !== 200) {
            throw new Error(`장바구니 준비 실패 (사용자 ${USER_OFFSET + vu}): ${res.status} ${res.body}`);
        }
    }
    console.log(`장바구니 준비 완료 (${USERS}명)`);
}

export function setup() {
    waitForSeed();
    if (TARGET === 'payment') {
        prepareCarts();
    }
}

// 중복 요청은 4xx로 거절되는 것이 정상이므로 4xx는 실패로 집계하지 않음
function params(token, name) {
    return {
        headers: {
            Authorization: `Bearer ${token}`,
            'Content-Type': 'application/json',
        },
        tags: { name: name },
        responseCallback: http.expectedStatuses({ min: 200, max: 499 }),
    };
}

function sendConcurrently(request) {
    const requests = [];
    for (let i = 0; i < CONCURRENCY; i++) {
        requests.push(request);
    }
    return http.batch(requests);
}

function record(responses, label) {
    let succeeded = 0;
    let firstRejected = null;
    let firstUnexpected = null;
    for (const res of responses) {
        if (res.status === 200) {
            succeeded++;
            success.add(1);
        } else if (res.status >= 400 && res.status < 500) {
            rejected.add(1);
            firstRejected = firstRejected || res;
        } else {
            // 5xx 또는 status 0(연결 실패)
            serverErrors.add(1);
            firstUnexpected = firstUnexpected || res;
        }
    }
    // 거절 사유는 첫 번째 사용자 것만 남겨 어떤 이유로 거절됐는지 확인
    if (__VU === 1 && firstRejected) {
        console.log(`${label} 거절 응답 예시: ${firstRejected.status} ${firstRejected.body}`);
    }
    // 예상하지 못한 응답은 사용자당 한 번만 기록해 로그가 넘치지 않게 함
    if (firstUnexpected) {
        console.warn(
            `${label} 예상하지 못한 응답: ${firstUnexpected.status} ${firstUnexpected.error || firstUnexpected.body}`
        );
    }
    if (succeeded > 1) {
        duplicateUsers.add(1);
    }
    check(succeeded, { [`${label} 한 번만 성공`]: (count) => count === 1 }, { consistency: 'once' });
    checkedUsers.add(1);
}

export function coupon() {
    const token = customerToken(USER_OFFSET + __VU);
    const request = [
        'POST',
        `${BASE_URL}/v1/coupons/issued/${COUPON_ID}`,
        null,
        params(token, 'POST /v1/coupons/issued/{couponId}'),
    ];
    record(sendConcurrently(request), '쿠폰 발급');
}

export function payment() {
    const token = customerToken(USER_OFFSET + __VU);
    // 같은 결제 ID를 담은 같은 주문 요청을 동시에 보냄 (장바구니는 setup에서 준비)
    const body = JSON.stringify({
        orderType: 'TAKEOUT',
        couponNumber: null,
        paymentId: paymentId(MENU_PRICE),
        isCashReceipt: false,
        totalAmount: MENU_PRICE,
        discountAmount: 0,
    });
    const request = ['POST', `${BASE_URL}/v1/orders`, body, params(token, 'POST /v1/orders')];
    record(sendConcurrently(request), '같은 결제 ID 주문');
}

// 서로 다른 사용자 100명이 동시에 장바구니에 담기만 함 (중복 판정 대상이 아님)
export function cart() {
    const token = customerToken(USER_OFFSET + __VU);
    const res = http.post(
        `${BASE_URL}/v1/cart`,
        JSON.stringify({ menuId: MENU_IDS[0], quantity: 1, optionIdList: [] }),
        params(token, 'POST /v1/cart')
    );
    record([res], '장바구니 담기');
}