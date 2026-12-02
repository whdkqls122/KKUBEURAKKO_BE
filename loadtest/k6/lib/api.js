import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, STORE_ID } from './config.js';

// URL에 ID가 들어가는 요청은 name 태그로 묶어 지표가 ID별로 흩어지지 않게 함
function params(token, name) {
    return {
        headers: {
            Authorization: `Bearer ${token}`,
            'Content-Type': 'application/json',
        },
        tags: { name: name },
    };
}

// 결제 ID 형식: lt-{최종 금액}-{영문·숫자} (WireMock 매핑과 같은 형식)
export function paymentId(amount) {
    const random = Math.random().toString(36).slice(2, 10);
    return `lt-${amount}-v${__VU}i${__ITER}${random}`;
}

export function getMenuGroups(token) {
    const res = http.get(
        `${BASE_URL}/v1/menu/menu-group/${STORE_ID}`,
        params(token, 'GET /v1/menu/menu-group/{storeId}')
    );
    check(res, { '메뉴 그룹 조회 200': (r) => r.status === 200 });
    return res;
}

export function getMenuDetail(token, menuId) {
    const res = http.get(
        `${BASE_URL}/v1/menu/detail/${menuId}`,
        params(token, 'GET /v1/menu/detail/{menuId}')
    );
    check(res, { '메뉴 상세 조회 200': (r) => r.status === 200 });
    return res;
}

// 서버가 주문 후 장바구니를 비우지 않으므로, 매 여정 시작 전에 비움
export function clearCart(token) {
    const res = http.get(`${BASE_URL}/v1/cart`, params(token, 'GET /v1/cart'));
    check(res, { '장바구니 조회 200': (r) => r.status === 200 });
    if (res.status !== 200) {
        return;
    }
    const items = res.json('data.cartItemResponseDtoList') || [];
    for (const item of items) {
        const del = http.del(
            `${BASE_URL}/v1/cart/${item.cartItemId}`,
            null,
            params(token, 'DELETE /v1/cart/{cartItemId}')
        );
        check(del, { '장바구니 삭제 200': (r) => r.status === 200 });
    }
}

export function addCartItem(token, menuId, quantity) {
    const res = http.post(
        `${BASE_URL}/v1/cart`,
        JSON.stringify({ menuId: menuId, quantity: quantity, optionIdList: [] }),
        params(token, 'POST /v1/cart')
    );
    check(res, { '장바구니 담기 200': (r) => r.status === 200 });
    return res;
}

export function createOrder(token, finalAmount, couponNumber = null, discountAmount = 0) {
    const body = {
        orderType: 'TAKEOUT',
        couponNumber: couponNumber,
        paymentId: paymentId(finalAmount),
        isCashReceipt: false,
        totalAmount: finalAmount + discountAmount,
        discountAmount: discountAmount,
    };
    const res = http.post(`${BASE_URL}/v1/orders`, JSON.stringify(body), params(token, 'POST /v1/orders'));
    check(res, { '주문 200': (r) => r.status === 200 });
    return res;
}

export function getOrdersByStatus(token, status) {
    const res = http.get(
        `${BASE_URL}/v1/orders/${STORE_ID}/orders?status=${status}`,
        params(token, 'GET /v1/orders/{storeId}/orders')
    );
    check(res, { '관리자 주문 조회 200': (r) => r.status === 200 });
    return res;
}

export function acceptOrder(token, orderId, completionTime = 20) {
    const res = http.patch(
        `${BASE_URL}/v1/orders/${orderId}/accept?completionTime=${completionTime}`,
        null,
        params(token, 'PATCH /v1/orders/{orderId}/accept')
    );
    check(res, { '주문 수락 200': (r) => r.status === 200 });
    return res;
}