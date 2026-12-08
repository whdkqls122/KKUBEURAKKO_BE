package com.kkubeurakko.kkubeurakko_be.domain.portone.service;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.kkubeurakko.kkubeurakko_be.domain.orders.dto.CashReceiptRequestDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOnePaymentResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.portone.dto.PortOneVerifyInfoResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.Users;

public interface PortOneService {
	//포트원 본인인증 내역 조회
	PortOneVerifyInfoResponseDto getPortOneVerifyInfo(String identityVerificationId);

	//포트원 결제 취소 요청 메서드
	void cancelPortOnePayment(String paymentId);

	//포트원 결제 취소 재시도 요청 메서드
	void retryCancelPortOnePayment(String paymentId) throws JsonProcessingException;

	//현금 영수증 발급
	void issueCashReceipt(Users user, String paymentId, CashReceiptRequestDto cashReceiptRequestDto, int totalAmount);

	//현금 영수증 발급 취소
	void cancelIssueCashReceipt(String paymentId);

	//현금 영수증 발급 취소 재시도 요청 메서드
	void retryCancelIssueCashReceipt(String paymentId);

	//포트원 결제 내역 조회 후 우리 상점의 결제인지 검증 (상태와 무관)
	PortOnePaymentResponseDto getOwnPayment(String paymentId);

	//포트원 결제 내역 조회 후 우리 상점의 완료된 결제인지 검증
	PortOnePaymentResponseDto getPaidPayment(String paymentId);

	//기간 안에 완료 상태가 된 우리 상점 결제 목록 조회 (결제 대조용)
	List<PortOnePaymentResponseDto> getPaidPayments(OffsetDateTime from, OffsetDateTime until);
}
