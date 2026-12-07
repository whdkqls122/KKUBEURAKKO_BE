package com.kkubeurakko.kkubeurakko_be.domain.payments;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.kkubeurakko.kkubeurakko_be.TestFixture;
import com.kkubeurakko.kkubeurakko_be.domain.payments.entity.PaymentAttemptStatus;
import com.kkubeurakko.kkubeurakko_be.domain.payments.exception.InvalidPaymentException;
import com.kkubeurakko.kkubeurakko_be.domain.payments.service.PaymentAttemptService;
import com.kkubeurakko.kkubeurakko_be.domain.payments.service.PaymentReconciliationService;
import com.kkubeurakko.kkubeurakko_be.support.OrderIntegrationTestSupport;

/**
 * PortOne의 완료된 결제와 서버 기록 대조를 실제 MySQL로 검증
 * 주문 요청이 처리 기록을 남기기 전에 실패한 결제만 취소 대상으로 기록되는지 확인
 */
class PaymentReconciliationIntegrationTest extends OrderIntegrationTestSupport {

	private static final OffsetDateTime FROM = OffsetDateTime.parse("2026-12-04T09:45:00+09:00");
	private static final OffsetDateTime UNTIL = OffsetDateTime.parse("2026-12-07T09:45:00+09:00");

	@Autowired
	private PaymentReconciliationService paymentReconciliationService;
	@Autowired
	private PaymentAttemptService paymentAttemptService;

	@Test
	@DisplayName("서버 기록 없이 완료된 결제만 취소 요청으로 기록하고 환불 작업을 등록하며, 같은 결제로 늦게 온 주문 요청은 거절한다")
	void cancelUnrecordedPayment() throws JsonProcessingException {
		// given: 주문이 완료된 결제, 주문 처리 중인 결제, 서버에 아무 기록이 없는 결제
		String completed = newPaymentId();
		String processing = newPaymentId();
		String unrecorded = newPaymentId();
		paymentAttemptService.start(completed, false);
		transactionTemplate.executeWithoutResult(status -> paymentAttemptService.complete(completed));
		paymentAttemptService.start(processing, false);
		given(portOneService.getPaidPayments(FROM, UNTIL)).willReturn(List.of(
			TestFixture.createPortOnePaymentResponse(completed, "tx-" + completed, MENU_PRICE),
			TestFixture.createPortOnePaymentResponse(processing, "tx-" + processing, MENU_PRICE),
			TestFixture.createPortOnePaymentResponse(unrecorded, "tx-" + unrecorded, MENU_PRICE)
		));

		// when
		int requested = paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// then
		assertThat(requested).isEqualTo(1);
		assertThat(paymentAttemptService.findStatus(unrecorded)).contains(PaymentAttemptStatus.CANCEL_REQUESTED);
		assertThat(paymentAttemptService.findStatus(completed)).contains(PaymentAttemptStatus.COMPLETED);
		assertThat(paymentAttemptService.findStatus(processing)).contains(PaymentAttemptStatus.PROCESSING);
		verify(failedTaskService).saveRefundPaymentTask(eq(unrecorded), eq("UNRECORDED_PAYMENT"), anyString());
		verify(failedTaskService, never()).saveRefundPaymentTask(eq(completed), anyString(), anyString());
		verify(failedTaskService, never()).saveRefundPaymentTask(eq(processing), anyString(), anyString());

		// 같은 기간을 다시 대조해도 이미 기록된 결제라 다시 요청하지 않는다
		assertThat(paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL)).isZero();

		// 같은 결제로 늦게 도착한 주문 요청은 처리 기록 단계에서 거절된다
		assertThatThrownBy(() -> paymentAttemptService.start(unrecorded, false))
			.isInstanceOf(InvalidPaymentException.class);
	}
}