package com.kkubeurakko.kkubeurakko_be.domain.portone.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kkubeurakko.kkubeurakko_be.TestFixture;
import com.kkubeurakko.kkubeurakko_be.domain.payments.exception.InvalidPaymentException;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentsRequestDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentsResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.exception.PortOnePaymentHistoryException;

@ExtendWith(MockitoExtension.class)
class PortOneServiceImplTest {
	private static final String STORE_ID = "store-test-001";
	private static final String PAYMENT_ID = "payment-1";

	@Mock
	private RestTemplate restTemplate;
	@Mock
	private ObjectMapper objectMapper;
	@InjectMocks
	private PortOneServiceImpl portOneService;

	@BeforeEach
	void setUp() {
		ReflectionTestUtils.setField(portOneService, "storeId", STORE_ID);
		ReflectionTestUtils.setField(portOneService, "requestUri", "https://api.portone.test");
		ReflectionTestUtils.setField(portOneService, "secretKey", "test-secret");
	}

	private void givenPortOneResponse(PortOnePaymentResponseDto response) {
		given(restTemplate.exchange(
			anyString(),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentResponseDto.class)
		)).willReturn(ResponseEntity.ok(response));
	}

	/** TestFixture 응답에서 상태·상점만 바꾼 결제 응답 */
	private PortOnePaymentResponseDto payment(String status, String storeId, int total) {
		PortOnePaymentResponseDto base = TestFixture.createPortOnePaymentResponse(PAYMENT_ID, "tx-1", total);
		return new PortOnePaymentResponseDto(status, base.id(), base.transactionId(), storeId, base.amount(),
			base.method());
	}

	@Test
	@DisplayName("우리 상점의 완료된 결제면 결제 정보를 반환한다")
	void getPaidPayment_success() {
		givenPortOneResponse(payment("PAID", STORE_ID, 36000));

		PortOnePaymentResponseDto result = portOneService.getPaidPayment(PAYMENT_ID);

		assertThat(result.status()).isEqualTo("PAID");
	}

	@Test
	@DisplayName("결제가 완료 상태가 아니면 InvalidPaymentException이 발생한다")
	void getPaidPayment_notPaid() {
		givenPortOneResponse(payment("READY", STORE_ID, 36000));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(InvalidPaymentException.class)
			.hasMessage("결제가 완료되지 않았습니다.");
	}

	@Test
	@DisplayName("다른 상점의 결제면 InvalidPaymentException이 발생한다")
	void getPaidPayment_otherStore() {
		givenPortOneResponse(payment("PAID", "store-other", 36000));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(InvalidPaymentException.class)
			.hasMessage("결제 상점 정보가 일치하지 않습니다.");
	}

	@Test
	@DisplayName("PortOne 응답이 비어 있으면 InvalidPaymentException이 발생한다")
	void getPaidPayment_emptyBody() {
		given(restTemplate.exchange(
			anyString(),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentResponseDto.class)
		)).willReturn(ResponseEntity.ok(null));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(InvalidPaymentException.class)
			.hasMessage("결제 정보를 확인할 수 없습니다.");
	}

	@Test
	@DisplayName("조회된 결제 ID가 요청한 결제 ID와 다르면 InvalidPaymentException이 발생한다")
	void getPaidPayment_otherPaymentId() {
		PortOnePaymentResponseDto base = payment("PAID", STORE_ID, 36000);
		givenPortOneResponse(new PortOnePaymentResponseDto(
			base.status(), "payment-other", base.transactionId(), base.storeId(), base.amount(), base.method()));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(InvalidPaymentException.class)
			.hasMessage("결제 정보가 일치하지 않습니다.");
	}

	@Test
	@DisplayName("결제 금액 정보가 없으면 InvalidPaymentException이 발생한다")
	void getPaidPayment_noAmount() {
		PortOnePaymentResponseDto base = payment("PAID", STORE_ID, 36000);
		givenPortOneResponse(new PortOnePaymentResponseDto(
			base.status(), base.id(), base.transactionId(), base.storeId(), null, base.method()));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(InvalidPaymentException.class)
			.hasMessage("결제 금액 정보를 확인할 수 없습니다.");
	}

	@Test
	@DisplayName("PortOne이 오류 응답을 주면 PortOnePaymentHistoryException이 발생한다")
	void getPaidPayment_httpError() {
		given(restTemplate.exchange(
			anyString(),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentResponseDto.class)
		)).willThrow(new HttpClientErrorException(HttpStatus.NOT_FOUND));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(PortOnePaymentHistoryException.class);
	}

	@Test
	@DisplayName("PortOne 응답이 시간 초과되면 PortOnePaymentHistoryException이 발생한다")
	void getPaidPayment_timeout() {
		given(restTemplate.exchange(
			anyString(),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentResponseDto.class)
		)).willThrow(new ResourceAccessException("Read timed out"));

		assertThatThrownBy(() -> portOneService.getPaidPayment(PAYMENT_ID))
			.isInstanceOf(PortOnePaymentHistoryException.class);
	}

	@Test
	@DisplayName("우리 상점의 결제면 완료되지 않은 상태여도 결제 정보를 반환한다")
	void getOwnPayment_notPaid() {
		givenPortOneResponse(payment("CANCELLED", STORE_ID, 36000));

		PortOnePaymentResponseDto result = portOneService.getOwnPayment(PAYMENT_ID);

		assertThat(result.status()).isEqualTo("CANCELLED");
	}

	@Test
	@DisplayName("다른 상점의 결제면 상태와 무관하게 InvalidPaymentException이 발생한다")
	void getOwnPayment_otherStore() {
		givenPortOneResponse(payment("CANCELLED", "store-other", 36000));

		assertThatThrownBy(() -> portOneService.getOwnPayment(PAYMENT_ID))
			.isInstanceOf(InvalidPaymentException.class)
			.hasMessage("결제 상점 정보가 일치하지 않습니다.");
	}

	/** 결제 목록에 들어 있는 결제 한 건 */
	private PortOnePaymentResponseDto listedPayment(String paymentId, String status, String storeId) {
		PortOnePaymentResponseDto base = TestFixture.createPortOnePaymentResponse(paymentId, "tx-" + paymentId, 36000);
		return new PortOnePaymentResponseDto(status, paymentId, base.transactionId(), storeId, base.amount(),
			base.method());
	}

	private void givenPaymentsResponse(PortOnePaymentsResponseDto response) {
		given(restTemplate.exchange(
			any(URI.class),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentsResponseDto.class)
		)).willReturn(ResponseEntity.ok(response));
	}

	private void givenPaymentsResponses(PortOnePaymentsResponseDto first, PortOnePaymentsResponseDto second) {
		given(restTemplate.exchange(
			any(URI.class),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentsResponseDto.class)
		)).willReturn(ResponseEntity.ok(first), ResponseEntity.ok(second));
	}

	@Test
	@DisplayName("결제 목록은 우리 상점의 기간 안 완료 결제를 상태 변경 시각 기준으로 요청하고, JSON을 requestBody 쿼리 파라미터에 담는다")
	void getPaidPayments_request() throws Exception {
		// given
		OffsetDateTime from = OffsetDateTime.parse("2026-12-04T09:45:00+09:00");
		OffsetDateTime until = OffsetDateTime.parse("2026-12-07T09:45:00+09:00");
		given(objectMapper.writeValueAsString(any())).willReturn("{\"page\":{}}");
		givenPaymentsResponse(new PortOnePaymentsResponseDto(List.of(), null));

		// when
		portOneService.getPaidPayments(from, until);

		// then
		ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
		verify(objectMapper).writeValueAsString(body.capture());
		PortOnePaymentsRequestDto request = (PortOnePaymentsRequestDto)body.getValue();
		assertThat(request.page()).isEqualTo(new PortOnePaymentsRequestDto.Page(0, 100));
		assertThat(request.filter()).isEqualTo(new PortOnePaymentsRequestDto.Filter(
			STORE_ID, "STATUS_CHANGED_AT", "2026-12-04T09:45:00+09:00", "2026-12-07T09:45:00+09:00", List.of("PAID")));

		ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
		verify(restTemplate).exchange(
			uri.capture(), eq(HttpMethod.GET), any(HttpEntity.class), eq(PortOnePaymentsResponseDto.class));
		assertThat(uri.getValue().getPath()).isEqualTo("/payments");
		assertThat(uri.getValue().getQuery()).isEqualTo("requestBody={\"page\":{}}");
		// JSON의 중괄호와 따옴표는 인코딩되어 전송된다
		assertThat(uri.getValue().getRawQuery()).doesNotContain("{", "\"");
	}

	@Test
	@DisplayName("결제 목록을 마지막 페이지까지 조회하고 우리 상점의 완료된 결제만 반환한다")
	void getPaidPayments_allPages() throws Exception {
		// given: 페이지당 100건, 전체 101건이라 두 페이지를 조회한다
		given(objectMapper.writeValueAsString(any())).willReturn("{}");
		givenPaymentsResponses(
			new PortOnePaymentsResponseDto(
				List.of(listedPayment("payment-1", "PAID", STORE_ID), listedPayment("payment-2", "PAID", "store-other")),
				new PortOnePaymentsResponseDto.PageInfo(0, 100, 101)),
			new PortOnePaymentsResponseDto(
				List.of(listedPayment("payment-3", "CANCELLED", STORE_ID), listedPayment("payment-4", "PAID", STORE_ID)),
				new PortOnePaymentsResponseDto.PageInfo(1, 100, 101))
		);

		// when
		List<PortOnePaymentResponseDto> result =
			portOneService.getPaidPayments(OffsetDateTime.now(), OffsetDateTime.now());

		// then
		assertThat(result).extracting(PortOnePaymentResponseDto::id).containsExactly("payment-1", "payment-4");
		verify(restTemplate, times(2)).exchange(
			any(URI.class), eq(HttpMethod.GET), any(HttpEntity.class), eq(PortOnePaymentsResponseDto.class));
		// 같은 페이지를 반복하지 않고 0, 1페이지를 차례로 요청한다
		assertThat(capturedRequests()).extracting(request -> request.page().number()).containsExactly(0, 1);
	}

	@Test
	@DisplayName("한 기간의 결제가 조회 한도를 넘으면 기간을 반으로 나눠 각각 조회하고 중복 없이 합친다")
	void getPaidPayments_splitPeriod() throws Exception {
		// given: 전체 기간은 10,001건이라 한도(100페이지 x 100건)를 넘어 둘로 나눔
		// 경계 시각의 payment-1은 나눈 두 기간 모두에 나옴
		OffsetDateTime from = OffsetDateTime.parse("2026-12-04T09:45:00+09:00");
		OffsetDateTime until = OffsetDateTime.parse("2026-12-07T09:45:00+09:00");
		given(objectMapper.writeValueAsString(any())).willReturn("{}");
		given(restTemplate.exchange(
			any(URI.class),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentsResponseDto.class)
		)).willReturn(
			ResponseEntity.ok(new PortOnePaymentsResponseDto(
				List.of(listedPayment("payment-1", "PAID", STORE_ID)),
				new PortOnePaymentsResponseDto.PageInfo(0, 100, 10_001))),
			ResponseEntity.ok(new PortOnePaymentsResponseDto(
				List.of(listedPayment("payment-1", "PAID", STORE_ID)),
				new PortOnePaymentsResponseDto.PageInfo(0, 100, 1))),
			ResponseEntity.ok(new PortOnePaymentsResponseDto(
				List.of(listedPayment("payment-1", "PAID", STORE_ID), listedPayment("payment-2", "PAID", STORE_ID)),
				new PortOnePaymentsResponseDto.PageInfo(0, 100, 2))));

		//when
		List<PortOnePaymentResponseDto> result = portOneService.getPaidPayments(from, until);

		// then
		assertThat(result).extracting(PortOnePaymentResponseDto::id).containsExactly("payment-1", "payment-2");
		assertThat(capturedRequests()).extracting(request -> request.filter().from() + " ~ " + request.filter().until())
			.containsExactly(
				"2026-12-04T09:45:00+09:00 ~ 2026-12-07T09:45:00+09:00",
				"2026-12-04T09:45:00+09:00 ~ 2026-12-05T21:45:00+09:00",
				"2026-12-05T21:45:00+09:00 ~ 2026-12-07T09:45:00+09:00");
	}

	// ObjectMapper로 직렬화를 요청한 결제 목록 조회 조건을 순서대로
	private List<PortOnePaymentsRequestDto> capturedRequests() throws Exception {
		ArgumentCaptor<Object> bodies = ArgumentCaptor.forClass(Object.class);
		verify(objectMapper, atLeastOnce()).writeValueAsString(bodies.capture());
		return bodies.getAllValues().stream().map(PortOnePaymentsRequestDto.class::cast).toList();
	}

	@Test
	@DisplayName("결제 목록 조회 중 PortOne이 오류 응답을 주면 PortOnePaymentHistoryException이 발생한다")
	void getPaidPayments_error() throws Exception {
		// given
		given(objectMapper.writeValueAsString(any())).willReturn("{}");
		given(restTemplate.exchange(
			any(URI.class),
			eq(HttpMethod.GET),
			any(HttpEntity.class),
			eq(PortOnePaymentsResponseDto.class)
		)).willThrow(new HttpClientErrorException(HttpStatus.UNAUTHORIZED));

		// when & then
		assertThatThrownBy(() -> portOneService.getPaidPayments(OffsetDateTime.now(), OffsetDateTime.now()))
			.isInstanceOf(PortOnePaymentHistoryException.class);
	}
}