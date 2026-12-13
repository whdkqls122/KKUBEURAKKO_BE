package com.kkubeurakko.kkubeurakko_be.domain.orders;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.kkubeurakko.kkubeurakko_be.domain.orders.config.OrderSocketSender;
import com.kkubeurakko.kkubeurakko_be.domain.orders.service.OrderCreateFacadeService;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.Users;
import com.kkubeurakko.kkubeurakko_be.support.OrderIntegrationTestSupport;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

/**
 * 주문 커밋 후 알림을 보내는 동안 커넥션을 추가로 쓰지 않는지 검증
 * 주문 트랜잭션의 커넥션은 리스너가 끝날 때까지 반납되지 않으므로,
 * 리스너가 커넥션을 하나 더 요구하면 동시 주문에서 풀 전체가 교착
 */
class OrderNotificationConnectionIntegrationTest extends OrderIntegrationTestSupport {

	@MockitoSpyBean
	private OrderSocketSender orderSocketSender;
	@Autowired
	private OrderCreateFacadeService orderCreateFacadeService;
	@Autowired
	private DataSource dataSource;

	@Test
	@DisplayName("주문 커밋 후 알림을 보내는 동안 주문 트랜잭션의 커넥션 외에 커넥션을 더 쓰지 않는다")
	void sendOrder_withoutExtraConnection() throws Exception {
		// given: 알림을 보내는 순간의 활성 커넥션 수를 기록
		HikariPoolMXBean pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
		AtomicInteger activeWhileSending = new AtomicInteger(-1);
		willAnswer(invocation -> {
			activeWhileSending.set(pool.getActiveConnections());
			return invocation.callRealMethod();
		}).given(orderSocketSender).sendOrder(anyLong(), any());

		Users user = saveUserWithCart(newPhone());
		String paymentId = newPaymentId();
		givenPaidPayment(paymentId);
		given(orderNumberUtil.createOrderNumber(anyLong(), any())).willReturn("T-" + paymentId);

		// when
		orderCreateFacadeService.createOrder(takeoutRequest(paymentId), loginAs(user));

		// then: 반납 전인 주문 트랜잭션의 커넥션 1개만 사용 중
		assertThat(activeWhileSending.get()).isEqualTo(1);
	}
}