package com.kkubeurakko.kkubeurakko_be.domain.payments.scheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.kkubeurakko.kkubeurakko_be.domain.payments.service.PaymentReconciliationService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 주기적으로 PortOne의 완료된 결제와 서버 기록을 대조해, 기록 없이 남은 결제의 취소를 요청
 * 처리 기록이 있는 결제는 PaymentAttemptScheduler가 맡고, 여기서는 기록조차 없는 결제만 다룬다
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentReconciliationScheduler {
	// 결제 직후 주문 요청이 늦게 도착할 수 있으므로, 방치 감지와 같은 시간이 지난 결제만 대조한다
	static final Duration GRACE = PaymentAttemptScheduler.STALE_AFTER;
	// 서버가 멈춰 있던 동안 완료된 결제도 다시 대조할 수 있게 넉넉히 조회한다
	static final Duration LOOKBACK = Duration.ofDays(3);

	private final PaymentReconciliationService paymentReconciliationService;
	private final Clock clock;

	@Scheduled(fixedDelay = 600000)
	public void cancelUnrecordedPayments() {
		OffsetDateTime until = OffsetDateTime.now(clock).minus(GRACE);
		OffsetDateTime from = until.minus(LOOKBACK);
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