package com.kkubeurakko.kkubeurakko_be.domain.users;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.kkubeurakko.kkubeurakko_be.domain.orders.entity.Orders;
import com.kkubeurakko.kkubeurakko_be.domain.orders.entity.Status;
import com.kkubeurakko.kkubeurakko_be.domain.orders.repository.OrderRepository;
import com.kkubeurakko.kkubeurakko_be.domain.orders.service.OrderCreateFacadeService;
import com.kkubeurakko.kkubeurakko_be.domain.orders.service.OrderService;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.Users;
import com.kkubeurakko.kkubeurakko_be.domain.users.exception.InProgressOrderException;
import com.kkubeurakko.kkubeurakko_be.domain.users.service.UserVerifyFacadeService;
import com.kkubeurakko.kkubeurakko_be.support.OrderIntegrationTestSupport;

/**
 * 요청 범위의 영속성 컨텍스트(OSIV) 없이 회원 탈퇴가 끝까지 처리되는지 검증
 * 퍼사드를 직접 호출해 웹 요청이 없으므로 OSIV를 끈 상태와 같음
 */
class UserWithdrawIntegrationTest extends OrderIntegrationTestSupport {

	// local로 시작하는 사용자는 소셜 연결 해제(외부 API)를 호출하지 않음
	private static final String LOCAL_USER_PREFIX = "local_it-";

	@Autowired
	private UserVerifyFacadeService userVerifyFacadeService;
	@Autowired
	private OrderCreateFacadeService orderCreateFacadeService;
	@Autowired
	private OrderService orderService;
	@Autowired
	private OrderRepository orderRepository;

	private void withdraw(Users user) {
		userVerifyFacadeService.deleteUserAndUnlink(
			loginAs(user),
			new MockHttpServletRequest(),
			new MockHttpServletResponse()
		);
	}

	// 결제 완료된 포장 주문을 만들어 접수 대기(PENDING) 상태로 저장
	private Long createOrder(Users user) {
		String paymentId = newPaymentId();
		givenPaidPayment(paymentId);
		given(orderNumberUtil.createOrderNumber(anyLong(), any())).willReturn("T-" + paymentId);
		return orderCreateFacadeService.createOrder(takeoutRequest(paymentId), loginAs(user));
	}

	@Test
	@DisplayName("주문 이력이 없는 사용자가 탈퇴하면 사용자가 삭제된다")
	void withdraw_withoutOrders() {
		// given
		Users user = saveUserWithCart(LOCAL_USER_PREFIX, newPhone());

		// when
		withdraw(user);

		// then
		assertThat(userRepository.findByUserNumber(user.getUserNumber())).isEmpty();
	}

	@Test
	@DisplayName("완료된 주문이 있는 사용자가 탈퇴하면 사용자는 삭제되고 주문은 사용자 연결만 끊긴 채 남는다")
	void withdraw_withCompletedOrder() {
		// given
		Users user = saveUserWithCart(LOCAL_USER_PREFIX, newPhone());
		Long orderId = createOrder(user);
		orderService.completeOrder(orderId);

		// when
		withdraw(user);

		// then
		assertThat(userRepository.findByUserNumber(user.getUserNumber())).isEmpty();
		Boolean userRevoked = transactionTemplate.execute(status ->
			orderRepository.findById(orderId).orElseThrow().getUser() == null);
		assertThat(userRevoked).isTrue();
	}

	@Test
	@DisplayName("진행 중인 주문이 있는 사용자가 탈퇴하면 거절되고 사용자와 주문은 그대로 남는다")
	void withdraw_withInProgressOrder() {
		// given: 주문을 완료하지 않아 접수 대기(PENDING) 상태
		Users user = saveUserWithCart(LOCAL_USER_PREFIX, newPhone());
		Long orderId = createOrder(user);

		// when & then
		assertThatThrownBy(() -> withdraw(user))
			.isInstanceOf(InProgressOrderException.class);

		assertThat(userRepository.findByUserNumber(user.getUserNumber())).isPresent();
		transactionTemplate.executeWithoutResult(status -> {
			Orders order = orderRepository.findById(orderId).orElseThrow();
			assertThat(order.getUser().getUserNumber()).isEqualTo(user.getUserNumber());
			assertThat(order.getStatus()).isEqualTo(Status.PENDING);
		});
	}
}