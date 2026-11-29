package com.kkubeurakko.kkubeurakko_be.global.task.service;

import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.kkubeurakko.kkubeurakko_be.global.task.dto.FailedTaskResponseDto;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;

public interface FailedTaskService {
	void saveSocialUnlinkTask(
		String userNumber,
		String provider,
		String errorType,
		String errorMessage
	) throws JsonProcessingException;

	void saveRefundPaymentTask(
		String paymentId,
		String errorType,
		String errorMessage
	) throws JsonProcessingException;

	void saveCashReceiptCancelTask(
		String paymentId,
		String errorType,
		String errorMessage
	) throws JsonProcessingException;

	void markSuccess(FailedTask failedTask);

	void markFailure(FailedTask failedTask, Exception e);

	void markFailed(FailedTask failedTask);

	List<FailedTask> findRetryableTasks();

	List<FailedTaskResponseDto> findTasks(TaskStatus taskStatus);

	void markFinalFailure(FailedTask failedTask, Exception e);
}
