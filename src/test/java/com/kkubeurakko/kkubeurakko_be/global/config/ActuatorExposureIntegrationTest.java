package com.kkubeurakko.kkubeurakko_be.global.config;

import static org.assertj.core.api.Assertions.*;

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

import com.kkubeurakko.kkubeurakko_be.global.jwt.util.JwtUtil;
import com.kkubeurakko.kkubeurakko_be.support.IntegrationTestSupport;

/**
 * loadtest가 아닌 프로필에서는 지표 엔드포인트가 노출되지 않는지 검증
 * SecurityConfig가 /actuator/prometheus를 인증 없이 허용하므로, 노출 여부는 프로필 설정이 막아야 함
 */
class ActuatorExposureIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private TestRestTemplate restTemplate;

	@Autowired
	private JwtUtil jwtUtil;

	@Value("${spring.jwt.access-token-expiry}")
	private long accessTokenExpiry;

	@Test
	@DisplayName("loadtest가 아닌 프로필에서는 health만 열리고 prometheus 지표는 404다")
	void prometheusNotExposedOutsideLoadtest() {
		assertThat(restTemplate.getForEntity("/actuator/health", String.class).getStatusCode())
			.isEqualTo(HttpStatus.OK);
		assertThat(restTemplate.getForEntity("/actuator/prometheus", String.class).getStatusCode())
			.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("로그인한 사용자가 존재하지 않는 경로를 요청하면 500이 아니라 404다")
	void unknownPath_returnsNotFound() {
		// given: 없는 경로는 공개 목록에 없어 비로그인은 401이므로, 로그인한 요청으로 확인
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(jwtUtil.createAccessToken("it-user-404", "CUSTOMER", accessTokenExpiry));

		// when
		ResponseEntity<String> response = restTemplate.exchange(
			"/not-exists-path", HttpMethod.GET, new HttpEntity<>(headers), String.class);

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}
}