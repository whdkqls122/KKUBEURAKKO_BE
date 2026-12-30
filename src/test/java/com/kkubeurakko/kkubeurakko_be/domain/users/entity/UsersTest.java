package com.kkubeurakko.kkubeurakko_be.domain.users.entity;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UsersTest {

	@Test
	@DisplayName("빌더로 만든 사용자의 컬렉션은 빈 리스트로 초기화된다")
	void builder_initializesCollections() {
		Users user = Users.builder().build();

		assertThat(user.getUsersCoupons()).isNotNull().isEmpty();
		assertThat(user.getAddressesList()).isNotNull().isEmpty();
		assertThat(user.getOrdersList()).isNotNull().isEmpty();
	}
}