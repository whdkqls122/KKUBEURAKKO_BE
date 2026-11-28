package com.kkubeurakko.kkubeurakko_be.global.task.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kkubeurakko.kkubeurakko_be.global.task.dto.CashReceiptCancelPayload;
import com.kkubeurakko.kkubeurakko_be.global.task.dto.RefundPayload;
import com.kkubeurakko.kkubeurakko_be.global.task.dto.SocialUnlinkPayload;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskType;
import com.kkubeurakko.kkubeurakko_be.global.task.repository.FailedTaskRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class FailedTaskServiceImpl implements FailedTaskService {
	private final FailedTaskRepository failedTaskRepository;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void saveSocialUnlinkTask(
		String userNumber,
		String provider,
		String errorType,
		String errorMessage
	) throws JsonProcessingException {
		SocialUnlinkPayload payload = SocialUnlinkPayload.builder()
			.userNumber(userNumber)
			.provider(provider)
			.build();

		// 연결 해제를 한 번 시도해 실패한 뒤 호출되므로 그 실패를 1회로 셈
		failedTaskRepository.save(FailedTask.afterFirstFailure(
			TaskType.SOCIAL_UNLINK, toJson(payload), errorType, errorMessage, now()));
	}

	@Override
	@Transactional
	public void saveRefundPaymentTask(String paymentId, String errorType, String errorMessage)
		throws JsonProcessingException {
		RefundPayload payload = RefundPayload.builder()
			.paymentId(paymentId)
			.build();

		failedTaskRepository.save(FailedTask.pending(
			TaskType.REFUND_PAYMENT, toJson(payload), errorType, errorMessage, now()));
	}

	@Override
	@Transactional
	public void saveCashReceiptCancelTask(String paymentId, String errorType, String errorMessage)
		throws JsonProcessingException {
		CashReceiptCancelPayload payload = CashReceiptCancelPayload.builder()
			.paymentId(paymentId)
			.build();

		failedTaskRepository.save(FailedTask.pending(
			TaskType.CANCEL_CASH_RECEIPT, toJson(payload), errorType, errorMessage, now()));
	}

	// 스케줄러는 트랜잭션 밖에서 조회한 작업(준영속 상태)을 넘기므로 변경 감지 대신 명시적으로 저장
	@Override
	@Transactional
	public void markSuccess(FailedTask failedTask) {
		failedTask.markSuccess();
		failedTaskRepository.save(failedTask);
	}

	@Override
	@Transactional
	public void markFailure(FailedTask failedTask, Exception e) {
		failedTask.recordFailure(e.getMessage(), e.getClass().getSimpleName(), now());
		failedTaskRepository.save(failedTask);

		if (failedTask.getTaskStatus() == TaskStatus.FAILED) {
			logFinalFailure(failedTask);
		}
	}

	@Override
	@Transactional
	public void markFailed(FailedTask failedTask) {
		failedTask.markFailed();
		failedTaskRepository.save(failedTask);
		logFinalFailure(failedTask);
	}

	@Override
	@Transactional(readOnly = true)
	public List<FailedTask> findRetryableTasks() {
		return failedTaskRepository.findRetryableTasks(TaskStatus.PENDING, now());
	}

	private String toJson(Object payload) throws JsonProcessingException {
		return objectMapper.writeValueAsString(payload);
	}

	// 더 이상 자동으로 처리되지 않는 작업이라 수동 처리가 필요함을 남김
	private void logFinalFailure(FailedTask failedTask) {
		log.error("실패 작업 최종 실패, 수동 처리 필요 (id={}, type={}, payload={}, retryCount={}, lastErrorType={}, lastError={})",
			failedTask.getId(),
			failedTask.getTaskType(),
			failedTask.getPayload(),
			failedTask.getRetryCount(),
			failedTask.getLastErrorType(),
			failedTask.getLastErrorMessage());
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock);
	}
}