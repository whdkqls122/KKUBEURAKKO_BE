package com.kkubeurakko.kkubeurakko_be.global.task.repository;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskType;
import com.kkubeurakko.kkubeurakko_be.support.IntegrationTestSupport;

/**
 * 재시도 대상 조회 조건을 실제 MySQL로 검증
 * 다른 테스트가 만든 작업도 섞여 있으므로 이 테스트가 저장한 작업만 포함·제외 여부로 확인
 */
class FailedTaskRepositoryIntegrationTest extends IntegrationTestSupport {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 12, 0);

	@Autowired
	private FailedTaskRepository failedTaskRepository;

	private Long save(TaskStatus status, LocalDateTime nextRetryAt) {
		FailedTask task = FailedTask.builder()
			.taskType(TaskType.REFUND_PAYMENT)
			.payload("{\"paymentId\":\"it-" + UUID.randomUUID() + "\"}")
			.retryCount(0)
			.taskStatus(status)
			.nextRetryAt(nextRetryAt)
			.build();
		return failedTaskRepository.save(task).getId();
	}

	@Test
	@DisplayName("다음 시도 시각이 지났거나 같거나 비어 있는 PENDING 작업만 조회한다")
	void findRetryableTasks() {
		// given
		Long past = save(TaskStatus.PENDING, NOW.minusMinutes(1));
		Long exactlyNow = save(TaskStatus.PENDING, NOW);
		Long legacy = save(TaskStatus.PENDING, null);
		Long future = save(TaskStatus.PENDING, NOW.plusMinutes(1));
		Long succeeded = save(TaskStatus.SUCCESS, NOW.minusMinutes(1));
		Long failed = save(TaskStatus.FAILED, NOW.minusMinutes(1));

		// when
		List<Long> ids = failedTaskRepository.findRetryableTasks(TaskStatus.PENDING, NOW).stream()
			.map(FailedTask::getId)
			.toList();

		// then
		assertThat(ids).contains(past, exactlyNow, legacy);
		assertThat(ids).doesNotContain(future, succeeded, failed);
	}
}