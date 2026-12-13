package com.kkubeurakko.kkubeurakko_be.domain.orders.config;

import static org.mockito.Mockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import com.kkubeurakko.kkubeurakko_be.domain.orders.dto.OrderSocketResponse;

@ExtendWith(MockitoExtension.class)
class OrderSocketSenderTest {

	@Mock
	SimpMessagingTemplate messagingTemplate;
	@InjectMocks
	OrderSocketSender orderSocketSender;

	@Test
	@DisplayName("새 주문 알림을 매장 토픽으로 송신한다.")
	void sendOrder() {
		OrderSocketResponse orderSocketResponse = OrderSocketResponse.builder()
			.orderId(1L)
			.status("PENDING")
			.build();

		orderSocketSender.sendOrder(1L, orderSocketResponse);

		verify(messagingTemplate).convertAndSend("/topic/store/1", orderSocketResponse);
	}

	@Test
	@DisplayName("주문 상태 변경 WebSocket 송신을 검증한다.")
	void sendStatus() {
		OrderSocketResponse orderSocketResponse = OrderSocketResponse.builder()
			.orderId(1L)
			.status("ACCEPTED")
			.build();

		orderSocketSender.sendStatus(1L, orderSocketResponse);

		verify(messagingTemplate).convertAndSend("/topic/store/1", orderSocketResponse);
	}
}