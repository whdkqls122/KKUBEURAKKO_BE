package com.kkubeurakko.kkubeurakko_be.domain.payments.service;

import java.time.OffsetDateTime;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.kkubeurakko.kkubeurakko_be.domain.payments.repository.PaymentRepository;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.service.PortOneService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * PortOne의 완료된 결제와 서버 기록을 대조해, 서버에 아무 기록이 없는 결제의 취소를 요청
 * 주문 요청이 처리 기록(payment_attempt)을 남기기 전에 실패하면(요청 미도달, 서버 재시작, 커넥션 획득 실패 등)
 * 서버 기록만으로는 그 결제를 알 수 없으므로 PortOne 결제 목록을 기준으로 찾음
 * 외부 API를 호출하므로 트랜잭션을 열지 않고, 결제마다 별도 트랜잭션으로 기록
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentReconciliationServiceImpl implements PaymentReconciliationService {
	private final PortOneService portOneService;
	private final PaymentRepository paymentRepository;
	private final PaymentAttemptService paymentAttemptService;

	@Override
	public int cancelUnrecordedPayments(OffsetDateTime from, OffsetDateTime until) {
		int requested = 0;
		for (PortOnePaymentResponseDto payment : portOneService.getPaidPayments(from, until)) {
			String paymentId = payment.id();
			try {
				// 기록 조회가 실패해도 다음 결제는 계속 처리하도록 결제마다 예외를 격리
				if (isRecorded(paymentId)) {
					continue;
				}
				paymentAttemptService.registerUnrecordedCancel(paymentId);
				requested++;
				log.warn("서버 기록 없이 완료된 결제 취소 요청 (paymentId={})", paymentId);
			} catch (DataIntegrityViolationException e) {
				// 조회와 기록 사이에 같은 결제의 주문 요청이 처리 기록을 먼저 남긴 경우라 그 흐름에 맡긴다
				log.info("처리 기록이 먼저 생겨 취소 요청하지 않음 (paymentId={})", paymentId);
			} catch (Exception e) {
				// 다음 결제는 계속 처리하고, 이 결제는 다음 주기에 다시 대조한다
				log.error("기록 없는 결제 취소 요청 실패 (paymentId={})", paymentId, e);
			}
		}
		return requested;
	}

	// 처리 기록이 도입되기 전에 완료된 주문은 결제(Payments)만 있으므로 둘 다 확인
	private boolean isRecorded(String paymentId) {
		return paymentAttemptService.findStatus(paymentId).isPresent()
			|| paymentRepository.existsByPaymentId(paymentId);
	}
}