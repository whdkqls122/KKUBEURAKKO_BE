package com.kkubeurakko.kkubeurakko_be.domain.payments.scheduler;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.kkubeurakko.kkubeurakko_be.domain.payments.service.PaymentReconciliationService;
import com.kkubeurakko.kkubeurakko_be.domain.portone.exception.PortOnePaymentHistoryException;

@ExtendWith(MockitoExtension.class)
class PaymentReconciliationSchedulerTest {

	// 2026-12-07 10:00 (Asia/Seoul)
	private static final Clock FIXED_CLOCK =
		Clock.fixed(Instant.parse("2026-12-07T01:00:00Z"), ZoneId.of("Asia/Seoul"));

	@Mock
	private PaymentReconciliationService paymentReconciliationService;

	private PaymentReconciliationScheduler scheduler;

	@BeforeEach
	void setUp() {
		scheduler = new PaymentReconciliationScheduler(paymentReconciliationService, FIXED_CLOCK);
		// application.yml의 payment.reconciliation 기본값과 같은 값
		ReflectionTestUtils.setField(scheduler, "grace", Duration.ofMinutes(15));
		ReflectionTestUtils.setField(scheduler, "lookback", Duration.ofDays(3));
	}

	@Test
	@DisplayName("현재 시각에서 유예 시간(15분) 전까지, 그로부터 조회 범위(3일) 동안 완료된 결제를 대조한다")
	void cancelUnrecordedPayments_range() {
		// when
		scheduler.cancelUnrecordedPayments();

		// then
		verify(paymentReconciliationService).cancelUnrecordedPayments(
			OffsetDateTime.parse("2026-12-04T09:45:00+09:00"),
			OffsetDateTime.parse("2026-12-07T09:45:00+09:00"));
	}

	@Test
	@DisplayName("PortOne 조회가 실패해도 예외를 밖으로 던지지 않고 다음 주기를 기다린다")
	void cancelUnrecordedPayments_failure() {
		// given
		willThrow(new PortOnePaymentHistoryException("PortOne 결제 목록 조회 실패", null))
			.given(paymentReconciliationService).cancelUnrecordedPayments(any(), any());

		// when & then
		assertThatCode(() -> scheduler.cancelUnrecordedPayments()).doesNotThrowAnyException();
	}
}