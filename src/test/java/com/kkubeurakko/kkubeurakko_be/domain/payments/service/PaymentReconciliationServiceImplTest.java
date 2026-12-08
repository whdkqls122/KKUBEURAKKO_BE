package com.kkubeurakko.kkubeurakko_be.domain.payments.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import com.kkubeurakko.kkubeurakko_be.TestFixture;
import com.kkubeurakko.kkubeurakko_be.domain.payments.entity.PaymentAttemptStatus;
import com.kkubeurakko.kkubeurakko_be.domain.payments.repository.PaymentRepository;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.service.PortOneService;

@ExtendWith(MockitoExtension.class)
class PaymentReconciliationServiceImplTest {

	private static final OffsetDateTime FROM = OffsetDateTime.parse("2026-12-04T09:45:00+09:00");
	private static final OffsetDateTime UNTIL = OffsetDateTime.parse("2026-12-07T09:45:00+09:00");

	@Mock
	private PortOneService portOneService;
	@Mock
	private PaymentRepository paymentRepository;
	@Mock
	private PaymentAttemptService paymentAttemptService;
	@InjectMocks
	private PaymentReconciliationServiceImpl paymentReconciliationService;

	private PortOnePaymentResponseDto paid(String paymentId) {
		return TestFixture.createPortOnePaymentResponse(paymentId, "tx-" + paymentId, 18000);
	}

	@Test
	@DisplayName("처리 기록도 결제 기록도 없는 결제만 취소를 요청한다")
	void cancelOnlyUnrecorded() {
		// given
		given(portOneService.getPaidPayments(FROM, UNTIL))
			.willReturn(List.of(paid("attempted"), paid("legacy"), paid("unrecorded")));
		given(paymentAttemptService.findStatus("attempted")).willReturn(Optional.of(PaymentAttemptStatus.COMPLETED));
		// 처리 기록이 도입되기 전에 완료된 주문
		given(paymentAttemptService.findStatus("legacy")).willReturn(Optional.empty());
		given(paymentRepository.existsByPaymentId("legacy")).willReturn(true);
		given(paymentAttemptService.findStatus("unrecorded")).willReturn(Optional.empty());
		given(paymentRepository.existsByPaymentId("unrecorded")).willReturn(false);

		// when
		int requested = paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// then
		assertThat(requested).isEqualTo(1);
		verify(paymentAttemptService).registerUnrecordedCancel("unrecorded");
		verify(paymentAttemptService, never()).registerUnrecordedCancel("attempted");
		verify(paymentAttemptService, never()).registerUnrecordedCancel("legacy");
	}

	@Test
	@DisplayName("조회 뒤 같은 결제의 처리 기록이 먼저 생겼거나 기록에 실패해도 다음 결제를 처리한다")
	void continueAfterFailure() {
		// given
		given(portOneService.getPaidPayments(FROM, UNTIL))
			.willReturn(List.of(paid("raced"), paid("failed"), paid("unrecorded")));
		given(paymentAttemptService.findStatus(anyString())).willReturn(Optional.empty());
		given(paymentRepository.existsByPaymentId(anyString())).willReturn(false);
		willThrow(new DataIntegrityViolationException("Duplicate entry"))
			.given(paymentAttemptService).registerUnrecordedCancel("raced");
		willThrow(new RuntimeException("DB 연결 실패"))
			.given(paymentAttemptService).registerUnrecordedCancel("failed");

		// when
		int requested = paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// then
		assertThat(requested).isEqualTo(1);
		verify(paymentAttemptService).registerUnrecordedCancel("unrecorded");
	}

	@Test
	@DisplayName("한 결제의 기록 조회가 실패해도 다음 결제를 처리한다")
	void continueAfterRecordLookupFailure() {
		// given
		given(portOneService.getPaidPayments(FROM, UNTIL))
			.willReturn(List.of(paid("lookup-failed"), paid("unrecorded")));
		given(paymentAttemptService.findStatus("lookup-failed")).willThrow(new RuntimeException("DB 연결 실패"));
		given(paymentAttemptService.findStatus("unrecorded")).willReturn(Optional.empty());
		given(paymentRepository.existsByPaymentId("unrecorded")).willReturn(false);

		// when
		int requested = paymentReconciliationService.cancelUnrecordedPayments(FROM, UNTIL);

		// then
		assertThat(requested).isEqualTo(1);
		verify(paymentAttemptService).registerUnrecordedCancel("unrecorded");
		verify(paymentAttemptService, never()).registerUnrecordedCancel("lookup-failed");
	}
}