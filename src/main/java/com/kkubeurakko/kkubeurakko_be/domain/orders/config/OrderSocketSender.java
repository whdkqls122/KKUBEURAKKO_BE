package com.kkubeurakko.kkubeurakko_be.domain.orders.config;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import com.kkubeurakko.kkubeurakko_be.domain.orders.dto.OrderSocketResponse;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class OrderSocketSender {

	private final SimpMessagingTemplate messagingTemplate;

	public void sendOrder(Long storeId, OrderSocketResponse response) {
		messagingTemplate.convertAndSend(
			"/topic/store/" + storeId,
			response
		);
	}

	public void sendStatus(Long storeId, OrderSocketResponse response) {
		messagingTemplate.convertAndSend(
			"/topic/store/" + storeId,
			response
		);
	}
}