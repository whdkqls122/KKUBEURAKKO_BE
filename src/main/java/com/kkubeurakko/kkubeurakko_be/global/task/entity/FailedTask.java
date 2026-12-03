package com.kkubeurakko.kkubeurakko_be.global.task.entity;

import com.kkubeurakko.kkubeurakko_be.global.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import com.kkubeurakko.kkubeurakko_be.global.task.policy.TaskRetryPolicy;

import jakarta.persistence.Index;

@Entity
@Table(
	name = "failed_task",
	indexes = @Index(name = "idx_failed_task_status_next_retry", columnList = "task_status, next_retry_at")
)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
@Getter
public class FailedTask extends BaseEntity {
	private static final int ERROR_MESSAGE_MAX_LENGTH = 255;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@Enumerated(EnumType.STRING)
	@Column(name = "task_type", nullable = false)
	private TaskType taskType;
	@Lob
	@Column(name = "payload")
	private String payload;
	@Column(name = "retry_count", nullable = false)
	private int retryCount;
	@Enumerated(EnumType.STRING)
	@Column(name = "task_status", nullable = false)
	private TaskStatus taskStatus;
	@Column(name = "last_error_message")
	private String lastErrorMessage;
	@Column(name = "last_error_type")
	private String lastErrorType;
	// 다음 시도 시각. 이전에 저장된 작업은 null이며 바로 시도 대상
	@Column(name = "next_retry_at")
	private LocalDateTime nextRetryAt;
	// 외부 호출을 실제로 시도한 마지막 시각. 시도 없이 상태만 정리할 때는 바뀌지 않음
	@Column(name = "last_attempt_at")
	private LocalDateTime lastAttemptAt;

	// 시도 실패를 기록하고, 더 시도할 수 있으면 다음 시도 시각을 정하고 아니면 FAILED로 바꿈
	public void recordFailure(String errorMessage, String errorType, LocalDateTime now) {
		this.retryCount += 1;
		this.lastErrorMessage = truncate(errorMessage);
		this.lastErrorType = errorType;
		this.lastAttemptAt = now;

		if (TaskRetryPolicy.canRetry(retryCount)) {
			this.nextRetryAt = now.plus(TaskRetryPolicy.delayAfter(retryCount));
			return;
		}
		markFailed();
	}

	// 시도가 성공했거나 이미 같은 결과(예: 이미 취소된 결제)라 완료로 기록
	public void recordSuccess(LocalDateTime now) {
		this.lastAttemptAt = now;
		markSuccess();
	}

	// 시도했지만 재시도해도 결과가 같은 실패라 이번 오류를 남기고 바로 FAILED로 바꿈
	public void recordFinalFailure(String errorMessage, String errorType, LocalDateTime now) {
		this.retryCount += 1;
		this.lastErrorMessage = truncate(errorMessage);
		this.lastErrorType = errorType;
		this.lastAttemptAt = now;
		markFailed();
	}

	// 외부 호출 전에 등록하는 작업(아웃박스). 아직 시도하지 않았으므로 다음 스케줄 실행에서 바로 처리
	public static FailedTask pending(TaskType taskType, String payload, String errorType, String errorMessage,
		LocalDateTime now) {
		return FailedTask.builder()
			.taskType(taskType)
			.payload(payload)
			.retryCount(0)
			.taskStatus(TaskStatus.PENDING)
			.nextRetryAt(now)
			.lastErrorType(errorType)
			.lastErrorMessage(truncate(errorMessage))
			.build();
	}

	// 첫 시도가 이미 실패한 뒤 등록하는 작업. 그 실패를 1회로 세고 정책의 첫 대기 시간 뒤에 다시 시도
	public static FailedTask afterFirstFailure(TaskType taskType, String payload, String errorType,
		String errorMessage, LocalDateTime now) {
		return FailedTask.builder()
			.taskType(taskType)
			.payload(payload)
			.retryCount(1)
			.taskStatus(TaskStatus.PENDING)
			.nextRetryAt(now.plus(TaskRetryPolicy.delayAfter(1)))
			.lastAttemptAt(now)
			.lastErrorType(errorType)
			.lastErrorMessage(truncate(errorMessage))
			.build();
	}

	// 컬럼 길이를 넘는 메시지 때문에 작업 등록·실패 기록 저장 자체가 실패하지 않도록 자름
	private static String truncate(String message) {
		if (message == null || message.length() <= ERROR_MESSAGE_MAX_LENGTH) {
			return message;
		}
		return message.substring(0, ERROR_MESSAGE_MAX_LENGTH);
	}

	public void markFailed() {
		this.taskStatus = TaskStatus.FAILED;
	}

	public void markSuccess() {
		this.taskStatus = TaskStatus.SUCCESS;
	}
}
