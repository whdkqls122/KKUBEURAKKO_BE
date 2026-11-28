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

		saveNewTask(TaskType.SOCIAL_UNLINK, payload, errorType, errorMessage);
	}

	@Override
	@Transactional
	public void saveRefundPaymentTask(String paymentId, String errorType, String errorMessage)
		throws JsonProcessingException {
		RefundPayload payload = RefundPayload.builder()
			.paymentId(paymentId)
			.build();

		saveNewTask(TaskType.REFUND_PAYMENT, payload, errorType, errorMessage);
	}

	@Override
	@Transactional
	public void saveCashReceiptCancelTask(String paymentId, String errorType, String errorMessage)
		throws JsonProcessingException {
		CashReceiptCancelPayload payload = CashReceiptCancelPayload.builder()
			.paymentId(paymentId)
			.build();

		saveNewTask(TaskType.CANCEL_CASH_RECEIPT, payload, errorType, errorMessage);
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
	}

	@Override
	@Transactional
	public void markFailed(FailedTask failedTask) {
		failedTask.markFailed();
		failedTaskRepository.save(failedTask);
	}

	@Override
	@Transactional(readOnly = true)
	public List<FailedTask> findRetryableTasks() {
		return failedTaskRepository.findRetryableTasks(TaskStatus.PENDING, now());
	}

	private void saveNewTask(TaskType taskType, Object payload, String errorType, String errorMessage)
		throws JsonProcessingException {
		FailedTask failedTask = FailedTask.builder()
			.taskType(taskType)
			.payload(objectMapper.writeValueAsString(payload))
			.retryCount(0)
			.taskStatus(TaskStatus.PENDING)
			// 등록하자마자 다음 스케줄 실행에서 처리
			.nextRetryAt(now())
			.lastErrorType(errorType)
			.lastErrorMessage(errorMessage)
			.build();

		failedTaskRepository.save(failedTask);
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock);
	}
}