package com.kkubeurakko.kkubeurakko_be.global.loadtest;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.kkubeurakko.kkubeurakko_be.domain.cart.entity.Cart;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.CouponCategory;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.CouponType;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.Coupons;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.entity.Status;
import com.kkubeurakko.kkubeurakko_be.domain.coupons.repository.CouponRepository;
import com.kkubeurakko.kkubeurakko_be.domain.menus.entity.MenuGroups;
import com.kkubeurakko.kkubeurakko_be.domain.menus.entity.MenuStatus;
import com.kkubeurakko.kkubeurakko_be.domain.menus.entity.Menus;
import com.kkubeurakko.kkubeurakko_be.domain.menus.repository.MenuGroupRepository;
import com.kkubeurakko.kkubeurakko_be.domain.menus.repository.MenuRepository;
import com.kkubeurakko.kkubeurakko_be.domain.stores.entity.BusinessDay;
import com.kkubeurakko.kkubeurakko_be.domain.stores.entity.OperationType;
import com.kkubeurakko.kkubeurakko_be.domain.stores.entity.StoreBusinessHours;
import com.kkubeurakko.kkubeurakko_be.domain.stores.entity.Stores;
import com.kkubeurakko.kkubeurakko_be.domain.stores.repository.StoreBusinessHoursRepository;
import com.kkubeurakko.kkubeurakko_be.domain.stores.repository.StoreRepository;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.UserRole;
import com.kkubeurakko.kkubeurakko_be.domain.users.entity.Users;
import com.kkubeurakko.kkubeurakko_be.domain.users.repository.UserRepository;
import com.kkubeurakko.kkubeurakko_be.global.security.util.AesUtil;
import com.kkubeurakko.kkubeurakko_be.global.security.util.PhoneHashUtil;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 부하 테스트(loadtest 프로필)에서만 동작하는 테스트 데이터 준비
 * loadtest 프로필은 ddl-auto: create라 기동할 때마다 같은 초기 데이터로 시작
 * 가게는 AdminInitializer가 만드는 1번 가게를 사용
 */
@Component
@Profile("loadtest")
@RequiredArgsConstructor
@Slf4j
public class LoadTestDataInitializer {

	static final long STORE_ID = 1L;
	static final int MENU_COUNT = 5;
	// WireMock PortOne mock의 결제 금액과 같아야 주문이 통과함
	static final int MENU_PRICE = 18000;
	static final int USER_COUNT = 10_000;
	static final int COUPON_QUANTITY = 100_000;

	private final StoreRepository storeRepository;
	private final StoreBusinessHoursRepository businessHoursRepository;
	private final MenuGroupRepository menuGroupRepository;
	private final MenuRepository menuRepository;
	private final UserRepository userRepository;
	private final CouponRepository couponRepository;
	private final AesUtil aesUtil;
	private final PhoneHashUtil phoneHashUtil;

	@EventListener(ApplicationReadyEvent.class)
	@Transactional
	public void seed() {
		Stores store = storeRepository.findById(STORE_ID).orElseThrow();
		seedBusinessHours(store);
		List<Menus> menus = seedMenus(store);
		seedUsers();
		Coupons coupon = seedCoupon(store);

		log.info("부하 테스트 데이터 준비 완료 (storeId={}, menuIds={}, 사용자={}명, couponId={})",
			store.getId(), menus.stream().map(Menus::getId).toList(), USER_COUNT, coupon.getId());
	}

	// 주문번호 생성 시 영업일을 계산하므로 하루 종일 영업으로 설정
	// 관리자 화면의 "매일 같은 시간" 저장(saveSameTime)과 같이 월~일 7개 행으로 저장
	private void seedBusinessHours(Stores store) {
		for (BusinessDay day : BusinessDay.values()) {
			if (day == BusinessDay.ALLDAY) {
				continue;
			}
			businessHoursRepository.save(StoreBusinessHours.builder()
				.operationType(OperationType.SAME)
				.dayOfWeek(day)
				.openTime(LocalTime.of(0, 0))
				.closeTime(LocalTime.of(23, 59))
				.store(store)
				.build());
		}
	}

	private List<Menus> seedMenus(Stores store) {
		MenuGroups menuGroup = menuGroupRepository.save(MenuGroups.builder()
			.name("부하 테스트 메뉴")
			.menuStatus(MenuStatus.ON_SALE)
			.store(store)
			.build());

		List<Menus> menus = IntStream.rangeClosed(1, MENU_COUNT)
			.mapToObj(i -> Menus.builder()
				.name("테스트 치킨 " + i)
				.menuStatus(MenuStatus.ON_SALE)
				.price(MENU_PRICE)
				.menuGroup(menuGroup)
				.build())
			.toList();
		return menuRepository.saveAll(menus);
	}

	// 운영과 같이 전화번호는 암호화하고 조회용 해시를 저장
	private void seedUsers() {
		List<Users> users = new ArrayList<>(USER_COUNT);
		for (int i = 1; i <= USER_COUNT; i++) {
			String phone = String.format("010%08d", i);
			users.add(Users.builder()
				.userNumber(String.format("lt-user-%04d", i))
				.phone(aesUtil.encryptToBase64(phone))
				.phoneHash(phoneHashUtil.hash(phone))
				.nickname("부하테스트" + i)
				.name("부하테스트")
				.role(UserRole.CUSTOMER)
				.cart(Cart.builder().build())
				.build());
		}
		userRepository.saveAll(users);
	}

	private Coupons seedCoupon(Stores store) {
		return couponRepository.save(Coupons.builder()
			.name("부하 테스트 쿠폰")
			.discountAmount(1000)
			.minOrderAmount(0)
			.couponType(CouponType.ALL)
			.couponCategory(CouponCategory.EVENT)
			.validFrom(LocalDate.now())
			.validUntil(LocalDate.now().plusDays(30))
			.quantity(COUPON_QUANTITY)
			.status(Status.OFFER)
			.store(store)
			.build());
	}
}