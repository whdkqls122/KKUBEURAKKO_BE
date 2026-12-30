package com.kkubeurakko.kkubeurakko_be.domain.coupons.entity;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CouponsTest {

	@Test
	@DisplayName("빌더로 만든 쿠폰의 컬렉션은 빈 리스트로 초기화된다")
	void builder_initializesCollections() {
		Coupons coupon = Coupons.builder().build();

		assertThat(coupon.getUsersCouponsList()).isNotNull().isEmpty();
	}
}