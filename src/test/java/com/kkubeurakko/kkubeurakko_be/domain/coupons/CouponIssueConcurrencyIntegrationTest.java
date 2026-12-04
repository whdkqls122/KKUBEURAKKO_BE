package com.kkubeurakko.kkubeurakko_be.domain.coupons;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.CouponCategory;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.CouponType;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.Coupons;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.Status;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.repository.CouponRepository;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.service.CouponService;
import com.kkubeurakko.kkubeurakko_be.domain.stores.entity.Stores;
import com.kkubeurakko.kkubeurakko_be.domain.stores.repository.StoreRepository;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.Users;
import com.kkubeurakko.kkubeurakko_be.global.oauth.dto.CustomOAuth2User;
import com.kkubeurakko.kkubeurakko_be.support.OrderIntegrationTestSupport;

/**
 * 같은 사용자의 쿠폰 동시 발급을 실제 MySQL로 검증
 * 발급 여부 조회는 REPEATABLE READ 스냅샷을 봐서 동시 요청이 함께 통과할 수 있으므로, unique 제약이 막는지 확인
 */
class CouponIssueConcurrencyIntegrationTest extends OrderIntegrationTestSupport {

	private static final int THREAD_COUNT = 5;
	private static final int QUANTITY = 100;
	private static final long TIMEOUT_SECONDS = 60;

	@Autowired
	private CouponService couponService;
	@Autowired
	private CouponRepository couponRepository;
	@Autowired
	private StoreRepository storeRepository;
	@Autowired
	private JdbcTemplate jdbcTemplate;

	private Coupons saveCoupon() {
		Stores store = storeRepository.findById(STORE_ID).orElseThrow();
		return couponRepository.save(Coupons.builder()
			.name("동시 발급 테스트 쿠폰")
			.discountAmount(1000)
			.minOrderAmount(12000)
			.couponType(CouponType.DELIVERY)
			.couponCategory(CouponCategory.GENERAL)
			.validFrom(LocalDate.now().minusDays(1))
			.validUntil(LocalDate.now().plusDays(10))
			.quantity(QUANTITY)
			.status(Status.OFFER)
			.store(store)
			.build());
	}

	private int issuedCount(Users user, Coupons coupon) {
		return jdbcTemplate.queryForObject(
			"SELECT COUNT(*) FROM users_coupons WHERE users_number = ? AND coupons_id = ?",
			Integer.class, user.getUserNumber(), coupon.getId());
	}

	/**
	 * 발급 요청 하나를 테스트가 연 트랜잭션 안에서 실행
	 * 발급 내역을 먼저 조회해 REPEATABLE READ 스냅샷을 만들고, 모든 요청이 스냅샷을 만든 뒤 발급한다
	 * issueCoupon은 이 트랜잭션에 참여하므로 발급 여부 조회가 모두 미발급 스냅샷을 보고,
	 * 첫 요청 이후의 요청은 반드시 unique 제약에서 거절된다
	 */
	private Throwable issueAfterAllSnapshots(
		Users user, Coupons coupon, CustomOAuth2User customOAuth2User, CountDownLatch snapshotTaken
	) {
		try {
			transactionTemplate.executeWithoutResult(status -> {
				issuedCount(user, coupon);
				snapshotTaken.countDown();
				awaitAll(snapshotTaken);
				couponService.issueCoupon(coupon.getId(), customOAuth2User);
			});
			return null;
		} catch (Throwable t) {
			return t;
		}
	}

	private void awaitAll(CountDownLatch latch) {
		try {
			if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("다른 요청의 스냅샷 생성을 기다리다 시간 초과");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("스냅샷 대기 중 인터럽트", e);
		}
	}

	@Test
	@DisplayName("같은 사용자가 같은 쿠폰을 동시에 발급받으면 1장만 발급되고 나머지는 unique 제약으로 거절된다")
	void issueSameCouponConcurrently() throws Exception {
		// given
		Users user = saveUserWithCart();
		CustomOAuth2User customOAuth2User = loginAs(user);
		Coupons coupon = saveCoupon();

		ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);
		CountDownLatch snapshotTaken = new CountDownLatch(THREAD_COUNT);
		List<Throwable> failures = new ArrayList<>();

		// when: 모든 요청이 스냅샷을 만든 뒤 동시에 발급
		try {
			List<Future<Throwable>> results = new ArrayList<>();
			for (int i = 0; i < THREAD_COUNT; i++) {
				results.add(executor.submit(() -> issueAfterAllSnapshots(user, coupon, customOAuth2User, snapshotTaken)));
			}
			for (Future<Throwable> result : results) {
				Throwable failure = result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
				if (failure != null) {
					failures.add(failure);
				}
			}
		} finally {
			executor.shutdownNow();
		}

		// then
		assertThat(issuedCount(user, coupon)).isEqualTo(1);
		// 나머지는 발급 여부 조회가 아니라 unique 제약 위반으로 거절됐는지 확인
		assertThat(failures).hasSize(THREAD_COUNT - 1)
			.allSatisfy(failure -> assertThat(failure)
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage("이미 발급받은 쿠폰입니다.")
				.hasCauseInstanceOf(DataIntegrityViolationException.class));
		// 거절된 요청의 수량 감소는 롤백되어 1장만 차감
		assertThat(couponRepository.findById(coupon.getId()).orElseThrow().getQuantity())
			.isEqualTo(QUANTITY - 1);
	}
}