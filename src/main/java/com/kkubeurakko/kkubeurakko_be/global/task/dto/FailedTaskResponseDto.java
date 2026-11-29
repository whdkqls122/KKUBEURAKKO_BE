package com.kkubeurakko.kkubeurakko_be.global.task.dto;

import java.time.LocalDateTime;

import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskType;

/**
 * 관리자 실패 작업 조회 응답
 * targetId는 작업 대상 식별자로, 결제 취소 및 현금영수증 취소는 결제 ID, 소셜 연결 해제는 사용자 번호
 */
public record FailedTaskResponseDto(
	Long id,
	TaskType taskType,
	TaskStatus taskStatus,
	String targetId,
	int retryCount,
	String lastErrorType,
	String lastErrorMessage,
	LocalDateTime createdAt,
	LocalDateTime lastAttemptAt,
	LocalDateTime nextRetryAt
) {
	public static FailedTaskResponseDto of(FailedTask task, String targetId) {
		return new FailedTaskResponseDto(
			task.getId(),
			task.getTaskType(),
			task.getTaskStatus(),
			targetId,
			task.getRetryCount(),
			task.getLastErrorType(),
			task.getLastErrorMessage(),
			task.getCreateAt(),
			task.getUpdateAt(),
			task.getNextRetryAt()
		);
	}
}