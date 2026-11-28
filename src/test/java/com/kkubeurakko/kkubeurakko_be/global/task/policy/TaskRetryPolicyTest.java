package com.kkubeurakko.kkubeurakko_be.global.task.policy;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TaskRetryPolicyTest {

	@Test
	@DisplayName("실패할수록 다음 시도까지 기다리는 시간이 늘어난다")
	void delayGrows() {
		assertThat(TaskRetryPolicy.delayAfter(1)).isEqualTo(Duration.ofMinutes(1));
		assertThat(TaskRetryPolicy.delayAfter(2)).isEqualTo(Duration.ofMinutes(5));
		assertThat(TaskRetryPolicy.delayAfter(3)).isEqualTo(Duration.ofMinutes(30));
		assertThat(TaskRetryPolicy.delayAfter(4)).isEqualTo(Duration.ofHours(2));
	}

	@Test
	@DisplayName("첫 시도를 포함해 최대 5번까지 시도한다")
	void maxAttempts() {
		assertThat(TaskRetryPolicy.MAX_ATTEMPTS).isEqualTo(5);
		assertThat(TaskRetryPolicy.canRetry(4)).isTrue();
		assertThat(TaskRetryPolicy.canRetry(5)).isFalse();
	}

	@Test
	@DisplayName("더 시도할 수 없는 실패 횟수의 대기 시간은 거절한다")
	void delayAfter_invalid() {
		assertThatThrownBy(() -> TaskRetryPolicy.delayAfter(0))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TaskRetryPolicy.delayAfter(5))
			.isInstanceOf(IllegalArgumentException.class);
	}
}