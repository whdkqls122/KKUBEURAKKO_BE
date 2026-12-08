package com.kkubeurakko.kkubeurakko_be.domain.payments;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.time.OffsetDateTime;
import java.util.Arrays;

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

	/** PortOne 결제 목록에 주어진 결제들이 완료 상태로 나오도록 설정 */
	private void givenPaidInPortOne(String... paymentIds) {
		given(portOneService.getPaidPayments(FROM, UNTIL)).willReturn(Arrays.stream(paymentIds)
			.map(paymentId -> TestFixture.createPortOnePaymentResponse(paymentId, "tx-" + paymentId, MENU_PRICE))
			.toList());
	}

	/** 주문까지 완료된 결제 */
	private String completedPayment() {
		String paymentId = newPaymentId();
		paymentAttemptService.start(paymentId, false);
		transactionTemplate.executeWithoutResult(status -> paymentAttemptService.complete(paymentId));
		return paymentId;
	}

	/** 주문을 처리하고 있는 결제 */
	private String processingPayment() {
		String paymentId = newPaymentId();
		paymentAttemptService.start(paymentId, false);
		return paymentId;
	}

	@Test
	@DisplayName("서버 기록 없이 완료된 결제만 취소 요청으로 기록하고 환불 작업을 등록한다")
	void cancelUnrecordedPayment() throws JsonProcessingException {
		// given: 주문이 완료된 결제, 주문 처리 중인 결제, 서버에 아무 기록이 없는 결제
		String completed = completedPayment();
		String processing = processingPayment();
		String unrecorded = newPaymentId();
		givenPaidInPortOne(completed, processing, unrecorded);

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
	}

	@Test
	@DisplayName("취소 요청한 결제는 다시 대조해도 중복으로 요청하지 않고, 같은 결제로 늦게 온 주문 요청은 거절한다")
	void cancelUnrecordedPayment_once() {
		// given
		String unrecorded = newPaymentId();
		givenPaidInPortOne(unrecorded);
		paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// when & then
		assertThat(paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL)).isZero();
		assertThatThrownBy(() -> paymentAttemptService.start(unrecorded, false))
			.isInstanceOf(InvalidPaymentException.class);
	}

	@Test
	@DisplayName("환불 작업 등록에 실패하면 취소 요청 기록도 롤백되어, 다음 대조에서 다시 요청한다")
	void cancelUnrecordedPayment_rollbackWhenTaskFails() throws Exception {
		// given: 첫 대조에서는 환불 작업 등록이 실패한다
		String unrecorded = newPaymentId();
		givenPaidInPortOne(unrecorded);
		willThrow(new JsonProcessingException("직렬화 실패") {
		}).given(failedTaskService).saveRefundPaymentTask(eq(unrecorded), anyString(), anyString());

		// when
		int firstRequested = paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// then: 처리 기록만 남지 않고 함께 롤백된다
		assertThat(firstRequested).isZero();
		assertThat(paymentAttemptService.findStatus(unrecorded)).isEmpty();

		// when: 실패 원인이 사라진 뒤 다시 대조하면
		willCallRealMethod().given(failedTaskService).saveRefundPaymentTask(eq(unrecorded), anyString(), anyString());
		int retriedRequested = paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// then
		assertThat(retriedRequested).isEqualTo(1);
		assertThat(paymentAttemptService.findStatus(unrecorded)).contains(PaymentAttemptStatus.CANCEL_REQUESTED);
	}
}