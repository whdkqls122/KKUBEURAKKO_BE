package com.kkubeurakko.kkubeurakko_be.global.task.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kkubeurakko.kkubeurakko_be.global.task.dto.FailedTaskResponseDto;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskType;
import com.kkubeurakko.kkubeurakko_be.global.task.policy.TaskRetryPolicy;
import com.kkubeurakko.kkubeurakko_be.global.task.repository.FailedTaskRepository;

@ExtendWith(MockitoExtension.class)
class FailedTaskServiceImplTest {

	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
	private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 12, 0);
	private static final LocalDateTime LATER = NOW.plusHours(1);

	@Mock
	private FailedTaskRepository failedTaskRepository;
	@Mock
	private ObjectMapper objectMapper;

	private FailedTaskServiceImpl failedTaskService;

	@BeforeEach
	void setUp() {
		Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
		failedTaskService = new FailedTaskServiceImpl(failedTaskRepository, objectMapper, clock);
	}

	// 시도 시각이 유지되는지, 바뀌는지 구분하려고 다른 시각의 서비스를 따로 만듦
	private FailedTaskServiceImpl serviceAt(LocalDateTime time) {
		return new FailedTaskServiceImpl(failedTaskRepository, objectMapper, Clock.fixed(time.atZone(ZONE).toInstant(), ZONE));
	}

	private FailedTask refundTask(int retryCount) {
		return FailedTask.builder()
			.taskType(TaskType.REFUND_PAYMENT)
			.payload("{\"paymentId\":\"paymentid\"}")
			.retryCount(retryCount)
			.taskStatus(TaskStatus.PENDING)
			.build();
	}

	@Test
	@DisplayName("결제 취소 작업을 등록하면 PENDING으로 저장되고 바로 시도 대상이 된다")
	void saveRefundPaymentTask_dueImmediately() throws Exception {
		// given
		given(objectMapper.writeValueAsString(any())).willReturn("{\"paymentId\":\"paymentid\"}");

		// when
		failedTaskService.saveRefundPaymentTask("paymentid", "IllegalStateException", "배달 불가");

		// then
		ArgumentCaptor<FailedTask> captor = ArgumentCaptor.forClass(FailedTask.class);
		verify(failedTaskRepository).save(captor.capture());
		FailedTask saved = captor.getValue();
		assertThat(saved.getTaskType()).isEqualTo(TaskType.REFUND_PAYMENT);
		assertThat(saved.getTaskStatus()).isEqualTo(TaskStatus.PENDING);
		assertThat(saved.getRetryCount()).isZero();
		assertThat(saved.getNextRetryAt()).isEqualTo(NOW);
		assertThat(saved.getLastAttemptAt()).isNull();
	}

	@Test
	@DisplayName("소셜 연결 해제 작업은 이미 한 번 실패한 뒤 등록되므로 1회로 세고 1분 뒤에 다시 시도한다")
	void saveSocialUnlinkTask_countsFirstFailure() throws Exception {
		// given
		given(objectMapper.writeValueAsString(any())).willReturn("{\"userNumber\":\"kakao_1\"}");

		// when
		failedTaskService.saveSocialUnlinkTask("kakao_1", "KAKAO", "RestClientException", "unlink 실패");

		// then
		ArgumentCaptor<FailedTask> captor = ArgumentCaptor.forClass(FailedTask.class);
		verify(failedTaskRepository).save(captor.capture());
		FailedTask saved = captor.getValue();
		assertThat(saved.getTaskType()).isEqualTo(TaskType.SOCIAL_UNLINK);
		assertThat(saved.getTaskStatus()).isEqualTo(TaskStatus.PENDING);
		assertThat(saved.getRetryCount()).isEqualTo(1);
		assertThat(saved.getNextRetryAt()).isEqualTo(NOW.plusMinutes(1));
		assertThat(saved.getLastAttemptAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("작업을 등록할 때도 컬럼 길이를 넘는 오류 메시지는 잘라서 저장한다")
	void saveTask_truncatesLongMessage() throws Exception {
		// given
		given(objectMapper.writeValueAsString(any())).willReturn("{}");
		String longMessage = "x".repeat(1000);

		// when
		failedTaskService.saveRefundPaymentTask("paymentid", "IllegalStateException", longMessage);
		failedTaskService.saveSocialUnlinkTask("kakao_1", "KAKAO", "RestClientException", longMessage);

		// then
		ArgumentCaptor<FailedTask> captor = ArgumentCaptor.forClass(FailedTask.class);
		verify(failedTaskRepository, times(2)).save(captor.capture());
		assertThat(captor.getAllValues())
			.extracting(FailedTask::getLastErrorMessage)
			.allSatisfy(message -> assertThat(message).hasSize(255));
	}

	@Test
	@DisplayName("소셜 연결 해제 작업은 첫 실패를 포함해 총 5번째 실패에서 FAILED가 된다")
	void socialUnlink_totalAttemptsWithinPolicy() throws Exception {
		// given: 첫 실패를 1회로 세어 등록된 작업
		given(objectMapper.writeValueAsString(any())).willReturn("{}");
		failedTaskService.saveSocialUnlinkTask("kakao_1", "KAKAO", "RestClientException", "unlink 실패");
		ArgumentCaptor<FailedTask> captor = ArgumentCaptor.forClass(FailedTask.class);
		verify(failedTaskRepository).save(captor.capture());
		FailedTask task = captor.getValue();

		// when: 스케줄러 재시도 4번 실패
		for (int i = 0; i < TaskRetryPolicy.MAX_ATTEMPTS - 1; i++) {
			failedTaskService.markFailure(task, new RuntimeException("timeout"));
		}

		// then
		assertThat(task.getRetryCount()).isEqualTo(TaskRetryPolicy.MAX_ATTEMPTS);
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.FAILED);
	}

	@Test
	@DisplayName("성공 처리하면 상태를 SUCCESS로 바꾸고 시도 시각을 기록한다")
	void markSuccess() {
		// given
		FailedTask task = refundTask(0);

		// when
		failedTaskService.markSuccess(task);

		// then
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.SUCCESS);
		assertThat(task.getLastAttemptAt()).isEqualTo(NOW);
		verify(failedTaskRepository).save(task);
	}

	@Test
	@DisplayName("첫 실패면 횟수와 오류를 기록하고 1분 뒤로 다음 시도를 미룬다")
	void markFailure_firstFailure() {
		// given
		FailedTask task = refundTask(0);

		// when
		failedTaskService.markFailure(task, new RuntimeException("timeout"));

		// then
		assertThat(task.getRetryCount()).isEqualTo(1);
		assertThat(task.getLastErrorType()).isEqualTo("RuntimeException");
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.PENDING);
		assertThat(task.getNextRetryAt()).isEqualTo(NOW.plusMinutes(1));
		verify(failedTaskRepository).save(task);
	}

	@Test
	@DisplayName("실패가 쌓일수록 다음 시도까지의 간격이 늘어난다")
	void markFailure_backoffGrows() {
		// given: 이미 2번 실패한 작업
		FailedTask task = refundTask(2);

		// when
		failedTaskService.markFailure(task, new RuntimeException("timeout"));

		// then
		assertThat(task.getRetryCount()).isEqualTo(3);
		assertThat(task.getNextRetryAt()).isEqualTo(NOW.plusMinutes(30));
	}

	@Test
	@DisplayName("마지막 시도까지 실패하면 FAILED로 바꾼다")
	void markFailure_lastAttempt() {
		// given: 마지막 시도 직전까지 실패한 작업
		FailedTask task = refundTask(TaskRetryPolicy.MAX_ATTEMPTS - 1);

		// when
		failedTaskService.markFailure(task, new RuntimeException("timeout"));

		// then
		assertThat(task.getRetryCount()).isEqualTo(TaskRetryPolicy.MAX_ATTEMPTS);
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.FAILED);
		verify(failedTaskRepository).save(task);
	}

	@Test
	@DisplayName("오류 메시지가 컬럼 길이를 넘으면 잘라서 저장한다")
	void markFailure_truncatesLongMessage() {
		// given
		FailedTask task = refundTask(0);

		// when
		failedTaskService.markFailure(task, new RuntimeException("x".repeat(1000)));

		// then
		assertThat(task.getLastErrorMessage()).hasSize(255);
	}

	@Test
	@DisplayName("재시도할 수 없는 실패면 이번 오류와 시도 시각을 기록하고 FAILED로 바꾼다")
	void markFinalFailure_recordsCurrentError() {
		// given: NOW에 timeout으로 실패한 작업
		FailedTask task = refundTask(0);
		failedTaskService.markFailure(task, new RuntimeException("timeout"));

		// when: LATER에 재시도할 수 없는 오류로 실패
		serviceAt(LATER).markFinalFailure(task, new IllegalStateException("이미 다른 상점의 결제"));

		// then: 이전 오류가 아니라 이번 오류와 시각이 남음
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.FAILED);
		assertThat(task.getLastErrorType()).isEqualTo("IllegalStateException");
		assertThat(task.getLastErrorMessage()).isEqualTo("이미 다른 상점의 결제");
		assertThat(task.getRetryCount()).isEqualTo(2);
		assertThat(task.getLastAttemptAt()).isEqualTo(LATER);
	}

	@Test
	@DisplayName("시도 없이 상태만 정리하면 마지막 오류와 시도 시각을 그대로 둔다")
	void markFailed_keepsLastAttempt() {
		// given: NOW에 timeout으로 실패한 작업
		FailedTask task = refundTask(0);
		failedTaskService.markFailure(task, new RuntimeException("timeout"));

		// when: LATER에 시도 없이 정리
		serviceAt(LATER).markFailed(task);

		// then: 시도 시각은 정리 시각(LATER)이 아니라 마지막 시도 시각(NOW)
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.FAILED);
		assertThat(task.getLastErrorType()).isEqualTo("RuntimeException");
		assertThat(task.getLastErrorMessage()).isEqualTo("timeout");
		assertThat(task.getLastAttemptAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("시도한 적 없는 작업은 정리해도 시도 시각이 비어 있다")
	void markFailed_neverAttempted() {
		// given
		FailedTask task = refundTask(TaskRetryPolicy.MAX_ATTEMPTS);

		// when
		failedTaskService.markFailed(task);

		// then
		assertThat(task.getTaskStatus()).isEqualTo(TaskStatus.FAILED);
		assertThat(task.getLastAttemptAt()).isNull();
	}

	@Test
	@DisplayName("현재 시각 기준으로 시도할 때가 된 PENDING 작업을 조회한다")
	void findRetryableTasks_usesNow() {
		// when
		failedTaskService.findRetryableTasks();

		// then
		verify(failedTaskRepository).findRetryableTasks(TaskStatus.PENDING, NOW);
	}

	@Test
	@DisplayName("상태별 작업을 조회하고 payload에서 결제 ID나 사용자 번호를 대상 식별자로 꺼낸다")
	void findTasks_extractsTargetId() throws Exception {
		// given: readTree는 실제 파싱 결과를 쓰기 위해 실제 ObjectMapper로 위임
		ObjectMapper realMapper = new ObjectMapper();
		FailedTask refund = FailedTask.builder()
			.taskType(TaskType.REFUND_PAYMENT)
			.payload("{\"paymentId\":\"pay-1\"}")
			.taskStatus(TaskStatus.FAILED)
			.build();
		FailedTask unlink = FailedTask.builder()
			.taskType(TaskType.SOCIAL_UNLINK)
			.payload("{\"userNumber\":\"kakao_1\",\"provider\":\"KAKAO\"}")
			.taskStatus(TaskStatus.FAILED)
			.build();
		given(failedTaskRepository.findByTaskStatusOrderByIdDesc(TaskStatus.FAILED)).willReturn(List.of(refund, unlink));
		given(objectMapper.readTree(anyString())).willAnswer(inv -> realMapper.readTree(inv.getArgument(0, String.class)));

		// when
		List<FailedTaskResponseDto> result = failedTaskService.findTasks(TaskStatus.FAILED);

		// then
		assertThat(result)
			.extracting(FailedTaskResponseDto::taskType, FailedTaskResponseDto::targetId)
			.containsExactly(
				tuple(TaskType.REFUND_PAYMENT, "pay-1"),
				tuple(TaskType.SOCIAL_UNLINK, "kakao_1")
			);
	}

	@Test
	@DisplayName("payload 형식이 깨진 작업도 목록에서 빠지지 않고 대상 식별자만 비워 둔다")
	void findTasks_brokenPayload() throws Exception {
		// given
		FailedTask broken = FailedTask.builder()
			.taskType(TaskType.REFUND_PAYMENT)
			.payload("not-json")
			.taskStatus(TaskStatus.FAILED)
			.build();
		given(failedTaskRepository.findByTaskStatusOrderByIdDesc(TaskStatus.FAILED)).willReturn(List.of(broken));
		given(objectMapper.readTree("not-json")).willThrow(new com.fasterxml.jackson.core.JsonParseException(null, "깨진 JSON"));

		// when
		List<FailedTaskResponseDto> result = failedTaskService.findTasks(TaskStatus.FAILED);

		// then
		assertThat(result).hasSize(1);
		assertThat(result.get(0).targetId()).isNull();
	}
}