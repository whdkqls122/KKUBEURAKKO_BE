package com.kkubeurakko.kkubeurakko_be.domain.stores.entity;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StoresTest {

	@Test
	@DisplayName("빌더로 만든 매장의 컬렉션은 빈 리스트로 초기화된다")
	void builder_initializesCollections() {
		Stores store = Stores.builder().build();

		assertThat(store.getCouponsList()).isNotNull().isEmpty();
		assertThat(store.getMenuGroupsList()).isNotNull().isEmpty();
		assertThat(store.getSalesList()).isNotNull().isEmpty();
		assertThat(store.getStoreBusinessHoursList()).isNotNull().isEmpty();
		assertThat(store.getDeliveryRegionList()).isNotNull().isEmpty();
		assertThat(store.getStoreHolidayList()).isNotNull().isEmpty();
	}
}