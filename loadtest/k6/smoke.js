import { customerToken } from './lib/auth.js';
import { MENU_IDS, MENU_PRICE } from './lib/config.js';
import { addCartItem, clearCart, createOrder, getMenuDetail, getMenuGroups } from './lib/api.js';

// 스모크: 사용자 1명이 주문 1건을 끝까지 완료하는지 확인
export const options = {
    vus: 1,
    iterations: 1,
    thresholds: {
        checks: ['rate==1.0'],
        http_req_failed: ['rate==0'],
    },
};

export default function () {
    const token = customerToken(1);
    const menuId = MENU_IDS[0];
    const quantity = 2;

    getMenuGroups(token);
    getMenuDetail(token, menuId);
    clearCart(token);
    addCartItem(token, menuId, quantity);
    const res = createOrder(token, MENU_PRICE * quantity);
    console.log(`주문 응답: ${res.status} ${res.body}`);
}