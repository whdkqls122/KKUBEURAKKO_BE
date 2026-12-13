package com.kkubeurakko.kkubeurakko_be.domain.orders.dto;

/**
 * 주문 생성 이벤트
 * 알림 응답은 커밋 전에 주문 트랜잭션 안에서 만들어 담음 (커밋 후 리스너가 DB를 다시 쓰지 않도록)
 */
public record OrderCreatedEvent(Long orderId, Long storeId, OrderSocketResponse response) {
}