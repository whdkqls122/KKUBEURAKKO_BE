package com.kkubeurakko.kkubeurakko_be.global.task.controller;

import static org.assertj.core.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kkubeurakko.kkubeurakko_be.global.jwt.util.JwtUtil;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskType;
import com.kkubeurakko.kkubeurakko_be.global.task.repository.FailedTaskRepository;
import com.kkubeurakko.kkubeurakko_be.support.IntegrationTestSupport;

/**
 * 실제 서버에 JWT를 붙여 관리자 실패 작업 조회 API의 인가와 응답을 검증
 * 다른 테스트가 만든 작업도 섞여 있으므로 이 테스트가 저장한 작업만 포함·제외 여부로 확인
 */
class AdminFailedTaskApiIntegrationTest extends IntegrationTestSupport {

	private static final String URL = "/v1/admin/failed-tasks";

	@Autowired
	private TestRestTemplate restTemplate;
	@Autowired
	private FailedTaskRepository failedTaskRepository;
	@Autowired
	private JwtUtil jwtUtil;
	@Autowired
	private ObjectMapper objectMapper;

	@Value("${spring.jwt.admin-access-token-expiry}")
	private long accessTokenExpiry;

	private Long saveTask(TaskStatus status, String paymentId) {
		return failedTaskRepository.save(FailedTask.builder()
			.taskType(TaskType.REFUND_PAYMENT)
			.payload("{\"paymentId\":\"" + paymentId + "\"}")
			.retryCount(5)
			.taskStatus(status)
			.build()).getId();
	}

	private ResponseEntity<String> getAs(String role) {
		HttpHeaders headers = new HttpHeaders();
		if (role != null) {
			String userNumber = "it-" + UUID.randomUUID().toString().substring(0, 8);
			headers.setBearerAuth(jwtUtil.createAccessToken(userNumber, role, accessTokenExpiry));
		}
		return restTemplate.exchange(URL, HttpMethod.GET, new HttpEntity<>(headers), String.class);
	}

	@Test
	@DisplayName("관리자는 최종 실패 작업을 결제 ID와 함께 조회하고, 대기 중인 작업은 기본 조회에 포함되지 않는다")
	void admin_getsFailedTasks() throws Exception {
		// given
		String paymentId = "it-" + UUID.randomUUID();
		Long failedId = saveTask(TaskStatus.FAILED, paymentId);
		Long pendingId = saveTask(TaskStatus.PENDING, "it-" + UUID.randomUUID());

		// when
		ResponseEntity<String> response = getAs("ADMIN");

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		List<Long> ids = new ArrayList<>();
		JsonNode target = null;
		for (JsonNode task : objectMapper.readTree(response.getBody()).get("data")) {
			ids.add(task.get("id").asLong());
			if (task.get("id").asLong() == failedId) {
				target = task;
			}
		}
		assertThat(ids).contains(failedId).doesNotContain(pendingId);
		assertThat(target.get("targetId").asText()).isEqualTo(paymentId);
		assertThat(target.get("taskStatus").asText()).isEqualTo("FAILED");
	}

	@Test
	@DisplayName("고객은 403, 비로그인은 401을 받는다")
	void nonAdmin_rejected() {
		assertThat(getAs("CUSTOMER").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(getAs(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}