package com.kkubeurakko.kkubeurakko_be.domain.portone.service;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kkubeurakko.kkubeurakko_be.domain.orders.dto.CashReceiptRequestDto;
import com.kkubeurakko.kkubeurakko_be.domain.payments.exception.InvalidPaymentException;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.IssueCashReceiptCustomerInput;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PaymentAmountInput;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOneCashReceiptRequestDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOneErrorResponse;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentCancelRequestDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentsRequestDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentsResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOneVerifyInfoResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.entity.ErrorAction;
import com.kkubeurakko.kkubeurakko_be.domain.portone.entity.PortOneErrorType;
import com.kkubeurakko.kkubeurakko_be.domain.portone.exception.PortOnePaymentCancelException;
import com.kkubeurakko.kkubeurakko_be.domain.portone.exception.PortOnePaymentHistoryException;
import com.kkubeurakko.kkubeurakko_be.domain.portone.exception.PortOneVerifyException;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.Users;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class PortOneServiceImpl implements PortOneService {
	private final RestTemplate portOneRestTemplate;
	@Value("${spring.portOne.store-id}")
	private String storeId;
	@Value("${spring.portOne.request-uri}")
	private String requestUri;
	@Value("${spring.portOne.secret-key}")
	private String secretKey;
	@Value("${spring.portOne.payment.channel-key}")
	private String paymentChannelKey;
	private final ObjectMapper objectMapper;

	private static final String PAID_STATUS = "PAID";
	private static final int PAYMENTS_PAGE_SIZE = 100;
	// 한 기간에 조회할 최대 페이지 수. 넘으면 기간을 나눠 조회
	private static final int MAX_PAYMENTS_PAGES = 100;

	private PortOnePaymentResponseDto getPortOnePayment(String paymentId) {
		try {
			String url = requestUri + "/payments/" + paymentId;

			HttpEntity<Void> entity = new HttpEntity<>(createHeaders());

			ResponseEntity<PortOnePaymentResponseDto> response =
				portOneRestTemplate.exchange(url, HttpMethod.GET, entity, PortOnePaymentResponseDto.class);

			return response.getBody();

		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 결제 조회 실패 - payment: {}, status: {}, body: {}",
				paymentId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw new PortOnePaymentHistoryException("PortOne 결제 조회 실패: ", e);
		} catch (Exception e) {
			log.error("PortOne 결제 조회 중 예외 - paymentId: {}", paymentId, e);
			throw new PortOnePaymentHistoryException("PortOne 결제 조회 실패: ", e);
		}
	}

	@Override
	public PortOneVerifyInfoResponseDto getPortOneVerifyInfo(String identityVerificationId) {
		try {
			String url = requestUri + "/identity-verifications/" + identityVerificationId;

			HttpEntity<Void> entity = new HttpEntity<>(createHeaders());

			ResponseEntity<PortOneVerifyInfoResponseDto> response =
				portOneRestTemplate.exchange(url, HttpMethod.GET, entity, PortOneVerifyInfoResponseDto.class);

			return response.getBody();
		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 사용자 정보 조회 실패 - identityVerificationId: {}, status: {}, body: {}",
				identityVerificationId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw new PortOneVerifyException("PortOne 사용자 정보 조회 실패: 다시 요청 부탁드립니다.", e);
		} catch (Exception e) {
			log.error(
				"PortOne 결제 조회 중 예외 - identityVerificationId: {}",
				identityVerificationId,
				e
			);
			throw new PortOneVerifyException("PortOne 사용자 정보 조회 실패: 다시 요청 부탁드립니다.", e);
		}
	}

	// 결제 정보 저장 실패 시 -> 자동 환불 로직
	@Override
	public void cancelPortOnePayment(String paymentId) {
		try {
			doCancelPayment(paymentId);
			log.info("결제 취소 성공 - paymentId: {}", paymentId);

		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 결제 취소 실패 - payment: {}, status: {}, body: {}",
				paymentId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw convertToException(e);
		} catch (Exception e) {
			log.error("결제 취소 실패 - paymentId: {}", paymentId, e);
			throw new PortOnePaymentCancelException(
				"알 수 없는 오류",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		}
	}

	@Override
	public void retryCancelPortOnePayment(String paymentId) {
		try {
			doCancelPayment(paymentId);
			log.info("결제 취소 재시도 성공 - paymentId: {}", paymentId);

		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 결제 취소 재시도 실패 - paymentId: {}, status: {}, body: {}",
				paymentId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw convertToException(e);
		} catch (Exception e) {
			log.error("결제 취소 재시도 실패 - paymentId: {}", paymentId, e);
			throw new PortOnePaymentCancelException(
				"알 수 없는 오류",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		}
	}

	@Override
	public void issueCashReceipt(Users user, String paymentId,
		CashReceiptRequestDto cashReceiptRequestDto, int totalAmount) {
		try {
			String url = requestUri + "/cash-receipts";

			HttpHeaders headers = createHeaders();

			PaymentAmountInput amount = PaymentAmountInput.builder()
				.total(totalAmount)
				.build();

			IssueCashReceiptCustomerInput customer = IssueCashReceiptCustomerInput.builder()
				.identityNumber(cashReceiptRequestDto.identityNumber())
				.name(user.getName())
				.email(user.getEmail())
				.build();

			PortOneCashReceiptRequestDto body = PortOneCashReceiptRequestDto.builder()
				.storeId(storeId)
				.paymentId(paymentId)
				.channelKey(paymentChannelKey)
				.type(cashReceiptRequestDto.type())
				.orderName("치킨 주문")
				.currency("KRW")
				.amount(amount)
				.customer(customer)
				.build();

			HttpEntity<PortOneCashReceiptRequestDto> entity =
				new HttpEntity<>(body, headers);

			portOneRestTemplate.exchange(url, HttpMethod.POST, entity, Void.class);

			log.info("현금영수증 발급 성공 - paymentId: {}", paymentId);
		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 현금영수증 발급 실패 - paymentId: {}, status: {}, body: {}",
				paymentId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw new PortOnePaymentCancelException(
				"현금영수증 발급 실패",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		} catch (Exception e) {
			log.error("현금영수증 발급 실패 - paymentId: {}", paymentId, e);
			throw new PortOnePaymentCancelException(
				"알 수 없는 오류",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		}
	}

	@Override
	public void cancelIssueCashReceipt(String paymentId) {
		try {
			doCancelCashReceipt(paymentId);
			log.info("현금영수증 취소 성공 - paymentId: {}", paymentId);

		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 현금영수증 취소 실패 - paymentId: {}, status: {}, body: {}",
				paymentId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw new PortOnePaymentCancelException(
				"현금영수증 취소 실패",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		} catch (Exception e) {
			log.error("현금영수증 취소 실패 - paymentId: {}", paymentId, e);
			throw new PortOnePaymentCancelException(
				"알 수 없는 오류",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		}
	}

	@Override
	public void retryCancelIssueCashReceipt(String paymentId) {
		try {
			doCancelCashReceipt(paymentId);
			log.info("현금영수증 취소 재시도 성공 - paymentId: {}", paymentId);

		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 현금영수증 취소 재시도 실패 - paymentId: {}, status: {}, body: {}",
				paymentId,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw convertToException(e);
		} catch (Exception e) {
			log.error("현금영수증 취소 재시도 실패 - paymentId: {}", paymentId, e);
			throw new PortOnePaymentCancelException(
				"알 수 없는 오류",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		}
	}

	@Override
	public PortOnePaymentResponseDto getOwnPayment(String paymentId) {
		PortOnePaymentResponseDto payment = getPortOnePayment(paymentId);

		if (payment == null) {
			log.warn("결제 정보 없음 - paymentId: {}", paymentId);
			throw new InvalidPaymentException("결제 정보를 확인할 수 없습니다.");
		}
		// URL 해석 과정에서 다른 결제가 조회됐을 수 있으므로 요청한 결제인지 확인
		if (!paymentId.equals(payment.id())) {
			log.warn("결제 ID 불일치 - 요청: {}, 조회: {}", paymentId, payment.id());
			throw new InvalidPaymentException("결제 정보가 일치하지 않습니다.");
		}
		if (!storeId.equals(payment.storeId())) {
			log.warn("결제 상점 불일치 - paymentId: {}, storeId: {}", paymentId, payment.storeId());
			throw new InvalidPaymentException("결제 상점 정보가 일치하지 않습니다.");
		}
		return payment;
	}

	@Override
	public PortOnePaymentResponseDto getPaidPayment(String paymentId) {
		PortOnePaymentResponseDto payment = getOwnPayment(paymentId);

		if (!payment.isPaid()) {
			log.warn("결제 완료 상태가 아님 - paymentId: {}, status: {}", paymentId, payment.status());
			throw new InvalidPaymentException("결제가 완료되지 않았습니다.");
		}
		if (payment.amount() == null) {
			log.warn("결제 금액 정보 없음 - paymentId: {}", paymentId);
			throw new InvalidPaymentException("결제 금액 정보를 확인할 수 없습니다.");
		}
		return payment;
	}

	@Override
	public List<PortOnePaymentResponseDto> getPaidPayments(OffsetDateTime from, OffsetDateTime until) {
		// 기간을 나눠 조회하면 경계 시각의 결제가 두 번 나올 수 있어 결제 ID로 중복을 없앰
		Map<String, PortOnePaymentResponseDto> payments = new LinkedHashMap<>();
		collectPaidPayments(from, until, payments);
		return new ArrayList<>(payments.values());
	}

	// 한 기간의 결제가 조회 한도(최대 페이지 수 x 페이지 크기)를 넘으면 기간을 반으로 나눠 각각 조회
	private void collectPaidPayments(
		OffsetDateTime from, OffsetDateTime until, Map<String, PortOnePaymentResponseDto> payments
	) {
		PortOnePaymentsResponseDto response = getPaymentsPage(0, from, until);
		if (exceedsPageLimit(response)) {
			OffsetDateTime middle = middleOf(from, until);
			collectPaidPayments(from, middle, payments);
			collectPaidPayments(middle, until, payments);
			return;
		}
		for (int page = 0; ; page++) {
			if (response == null || response.items() == null || response.items().isEmpty()) {
				return;
			}
			// 필터로 요청했더라도 우리 상점의 완료된 결제만 다시 거른다
			response.items().stream()
				.filter(payment -> storeId.equals(payment.storeId()) && payment.isPaid())
				.forEach(payment -> payments.putIfAbsent(payment.id(), payment));
			if (isLastPage(response, page)) {
				return;
			}
			// 조회하는 동안 결제가 늘어 한도를 넘은 경우, 응답이 이상해도 무한히 조회하지 않음
			if (page + 1 >= MAX_PAYMENTS_PAGES) {
				throw new PortOnePaymentHistoryException(
					"PortOne 결제 목록이 " + MAX_PAYMENTS_PAGES + "페이지를 넘어 끝까지 조회하지 못했습니다. ("
						+ from + " ~ " + until + ")", null);
			}
			response = getPaymentsPage(page + 1, from, until);
		}
	}

	private boolean exceedsPageLimit(PortOnePaymentsResponseDto response) {
		return response != null && response.page() != null
			&& response.page().totalCount() > (long)MAX_PAYMENTS_PAGES * PAYMENTS_PAGE_SIZE;
	}

	private boolean isLastPage(PortOnePaymentsResponseDto response, int page) {
		return response.page() == null || (long)(page + 1) * PAYMENTS_PAGE_SIZE >= response.page().totalCount();
	}

	// 요청 시각은 초 단위로 보내므로 가운데 시각도 초 단위로 자르고, 더 나눌 수 없으면 중단
	private OffsetDateTime middleOf(OffsetDateTime from, OffsetDateTime until) {
		OffsetDateTime middle = from.plus(Duration.between(from, until).dividedBy(2)).truncatedTo(ChronoUnit.SECONDS);
		if (!middle.isAfter(from) || !middle.isBefore(until)) {
			throw new PortOnePaymentHistoryException(
				"더 나눌 수 없는 기간의 결제가 조회 한도를 넘었습니다. (" + from + " ~ " + until + ")", null);
		}
		return middle;
	}

	private PortOnePaymentsResponseDto getPaymentsPage(int page, OffsetDateTime from, OffsetDateTime until) {
		try {
			PortOnePaymentsRequestDto body =
				PortOnePaymentsRequestDto.paidBetween(storeId, page, PAYMENTS_PAGE_SIZE, from, until);
			// GET 요청은 본문 대신 requestBody 쿼리 파라미터에 JSON을 담고, JSON의 특수문자까지 인코딩한다
			URI uri = UriComponentsBuilder.fromUriString(requestUri + "/payments")
				.queryParam("requestBody", "{requestBody}")
				.encode()
				.buildAndExpand(objectMapper.writeValueAsString(body))
				.toUri();

			ResponseEntity<PortOnePaymentsResponseDto> response = portOneRestTemplate.exchange(
				uri, HttpMethod.GET, new HttpEntity<>(createHeaders()), PortOnePaymentsResponseDto.class);
			return response.getBody();

		} catch (HttpStatusCodeException e) {
			log.error(
				"PortOne 결제 목록 조회 실패 - page: {}, status: {}, body: {}",
				page,
				e.getStatusCode(),
				e.getResponseBodyAsString()
			);
			throw new PortOnePaymentHistoryException("PortOne 결제 목록 조회 실패", e);
		} catch (Exception e) {
			log.error("PortOne 결제 목록 조회 중 예외 - page: {}", page, e);
			throw new PortOnePaymentHistoryException("PortOne 결제 목록 조회 실패", e);
		}
	}

	private void doCancelCashReceipt(String paymentId) {
		String url = requestUri + "/payments/" + paymentId + "/cash-receipt/cancel";

		HttpEntity<Void> entity =
			new HttpEntity<>(createHeaders());

		portOneRestTemplate.exchange(url, HttpMethod.POST, entity, Void.class);
	}

	private void doCancelPayment(String paymentId) {
		String url = requestUri + "/payments/" + paymentId + "/cancel";

		PortOnePaymentCancelRequestDto body =
			PortOnePaymentCancelRequestDto.builder()
				.reason("주문 생성 실패로 인한 자동 취소")
				.build();

		HttpEntity<PortOnePaymentCancelRequestDto> entity =
			new HttpEntity<>(body, createHeaders());

		portOneRestTemplate.exchange(url, HttpMethod.POST, entity, Void.class);
	}

	private HttpHeaders createHeaders() {
		HttpHeaders headers = new HttpHeaders();
		headers.set("Authorization", "PortOne " + secretKey);
		headers.setContentType(MediaType.APPLICATION_JSON);
		return headers;
	}

	private PortOnePaymentCancelException convertToException(HttpStatusCodeException e) {
		try {
			PortOneErrorResponse error =
				objectMapper.readValue(e.getResponseBodyAsString(), PortOneErrorResponse.class);

			PortOneErrorType type = PortOneErrorType.from(error.type());

			return new PortOnePaymentCancelException(
				error.message(),
				type.getAction(),
				type,
				e
			);
		} catch (Exception ex) {
			return new PortOnePaymentCancelException(
				"알 수 없는 오류",
				ErrorAction.RETRY,
				PortOneErrorType.UNKNOWN,
				e
			);
		}
	}
}
