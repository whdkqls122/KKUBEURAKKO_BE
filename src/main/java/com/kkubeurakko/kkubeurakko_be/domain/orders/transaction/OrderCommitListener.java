package com.kkubeurakko.kkubeurakko_be.domain.orders.transaction;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.kkubeurakko.kkubeurakko_be.domain.orders.config.OrderSocketSender;
import com.kkubeurakko.kkubeurakko_be.domain.orders.dto.OrderCreatedEvent;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class OrderCommitListener {
	private final OrderSocketSender orderSocketSender;

	/**
	 * 커밋 전에 만든 알림 응답 전송만 수행
	 * 이 시점에는 주문 트랜잭션의 커넥션이 아직 반납 전이라, 여기서 DB를 쓰면 주문 1건이 커넥션 2개를 쥐게함
	 */
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void handleOrderCreated(OrderCreatedEvent event) {
		try {
			orderSocketSender.sendOrder(event.storeId(), event.response());

			log.info(
				"주문 커밋 후 매장 소켓 전송 성공 (orderId={}, storeId={})",
				event.orderId(),
				event.storeId()
			);
		} catch (Exception e) {
			log.error(
				"주문 커밋 후 매장 소켓 전송 실패 (orderId={}, storeId={})",
				event.orderId(),
				event.storeId(),
				e
			);
		}
	}
}