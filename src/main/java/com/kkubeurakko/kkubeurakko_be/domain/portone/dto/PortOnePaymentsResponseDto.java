package com.kkubeurakko.kkubeurakko_be.domain.portone.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** PortOne 결제 다건 조회(GET /payments) 응답 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PortOnePaymentsResponseDto(
	List<PortOnePaymentResponseDto> items,
	PageInfo page
) {
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record PageInfo(int number, int size, int totalCount) {
	}
}