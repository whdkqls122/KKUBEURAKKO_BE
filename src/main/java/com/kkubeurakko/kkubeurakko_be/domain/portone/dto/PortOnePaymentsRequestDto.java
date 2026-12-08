package com.kkubeurakko.kkubeurakko_be.domain.portone.dto;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * PortOne 결제 다건 조회(GET /payments) 요청 정보
 * GET 요청이라 본문 대신 requestBody 쿼리 파라미터에 JSON으로 담아 보낸다
 */
public record PortOnePaymentsRequestDto(
	Page page,
	Filter filter
) {
	// RFC 3339 형식. OffsetDateTime.toString()은 초가 0이면 생략하므로 형식을 고정한다
	private static final DateTimeFormatter RFC_3339 = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
	private static final String STATUS_CHANGED_AT = "STATUS_CHANGED_AT";
	private static final String PAID = "PAID";

	public record Page(int number, int size) {
	}

	public record Filter(
		String storeId,
		String timestampType,
		String from,
		String until,
		List<String> status
	) {
	}

	/** 기간 안에 완료(PAID) 상태가 된 우리 상점 결제 조회 */
	public static PortOnePaymentsRequestDto paidBetween(
		String storeId, int pageNumber, int pageSize, OffsetDateTime from, OffsetDateTime until
	) {
		return new PortOnePaymentsRequestDto(
			new Page(pageNumber, pageSize),
			new Filter(storeId, STATUS_CHANGED_AT, format(from), format(until), List.of(PAID))
		);
	}

	private static String format(OffsetDateTime time) {
		return time.truncatedTo(ChronoUnit.SECONDS).format(RFC_3339);
	}
}