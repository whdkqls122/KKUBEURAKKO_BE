package com.kkubeurakko.kkubeurakko_be.domain.payments.scheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.kkubeurakko.kkubeurakko_be.domain.payments.service.PaymentReconciliationService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 주기적으로 PortOne의 완료된 결제와 서버 기록을 대조해, 기록 없이 남은 결제의 취소를 요청
 * 처리 기록이 있는 결제는 PaymentAttemptScheduler가 맡고, 여기서는 기록조차 없는 결제만 다룬다
 * 주기·유예 시간·조회 범위는 payment.reconciliation 설정값으로 정한다
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentReconciliationScheduler {
	private final PaymentReconciliationService paymentReconciliationService;
	private final Clock clock;

	// 결제 직후 주문 요청이 늦게 도착할 수 있으므로 이 시간이 지난 결제만 대조한다
	@Value("${payment.reconciliation.grace}")
	private Duration grace;
	// 서버가 멈춰 있던 동안 완료된 결제도 다시 대조할 수 있게 넉넉히 조회한다
	@Value("${payment.reconciliation.lookback}")
	private Duration lookback;

	@Scheduled(fixedDelayString = "${payment.reconciliation.fixed-delay}")
	public void cancelUnrecordedPayments() {
		OffsetDateTime until = OffsetDateTime.now(clock).minus(grace);
		OffsetDateTime from = until.minus(lookback);
		try {
			int requested = paymentReconciliationService.cancelUnrecordedPayments(from, until);
			if (requested > 0) {
				log.warn("기록 없는 결제 {}건 취소 요청 ({} ~ {})", requested, from, until);
			}
		} catch (Exception e) {
			// PortOne 조회 실패 등은 다음 주기에 같은 기간을 다시 대조한다
			log.error("결제 대조 실패 ({} ~ {})", from, until, e);
		}
	}
}