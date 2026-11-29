package com.kkubeurakko.kkubeurakko_be.global.task.dto;

import java.time.LocalDateTime;

import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskType;

/**
 * 관리자 실패 작업 조회 응답
 * targetId는 작업 대상 식별자로, 결제 취소·현금영수증 취소는 결제 ID, 소셜 연결 해제는 사용자 번호
 * lastAttemptAt은 외부 호출을 실제로 시도한 마지막 시각이며, 시도 없이 상태만 정리한 경우에는 바뀌지 않음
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
			task.getLastAttemptAt(),
			task.getNextRetryAt()
		);
	}
}