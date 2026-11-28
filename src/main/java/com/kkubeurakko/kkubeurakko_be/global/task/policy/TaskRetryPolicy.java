package com.kkubeurakko.kkubeurakko_be.global.task.policy;

import java.time.Duration;
import java.util.List;

/**
 * 실패 작업 재시도 정책
 * 외부 장애가 길어져도 시도 횟수를 금방 소진하지 않도록 실패할수록 다음 시도까지 오래 기다림 (지수 백오프)
 * 첫 시도 포함 최대 MAX_ATTEMPTS번 시도하고, 모두 실패하면 더 이상 시도하지 않음
 */
public final class TaskRetryPolicy {

	// n번째 실패 후 다음 시도까지 기다리는 시간 (1번째 실패 → 1분, 2번째 → 5분 ...)
	private static final List<Duration> DELAYS = List.of(
		Duration.ofMinutes(1),
		Duration.ofMinutes(5),
		Duration.ofMinutes(30),
		Duration.ofHours(2)
	);

	public static final int MAX_ATTEMPTS = DELAYS.size() + 1;

	private TaskRetryPolicy() {
	}

	/** 지금까지 실패한 횟수로 더 시도할 수 있는지 판단 */
	public static boolean canRetry(int failedAttempts) {
		return failedAttempts < MAX_ATTEMPTS;
	}

	/** failedAttempts번째 실패 후 다음 시도까지 기다릴 시간 */
	public static Duration delayAfter(int failedAttempts) {
		if (!canRetry(failedAttempts) || failedAttempts < 1) {
			throw new IllegalArgumentException("재시도할 수 없는 실패 횟수입니다: " + failedAttempts);
		}
		return DELAYS.get(failedAttempts - 1);
	}
}