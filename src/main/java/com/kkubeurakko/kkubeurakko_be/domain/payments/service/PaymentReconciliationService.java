package com.kkubeurakko.kkubeurakko_be.domain.payments.service;

import java.time.OffsetDateTime;

public interface PaymentReconciliationService {
	//기간 안에 완료된 PortOne 결제 중 서버 기록이 없는 결제의 취소를 요청하고, 요청한 건수를 반환
	int cancelUnrecordedPayments(OffsetDateTime from, OffsetDateTime until);
}