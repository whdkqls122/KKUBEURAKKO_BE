// 부하 테스트 공통 설정
// JWT_SECRET은 application-loadtest.yml의 가짜 키와 같은 값이어야 함 (실제 키를 넣지 말 것)
export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
export const JWT_SECRET = __ENV.JWT_SECRET || 'bG9hZHRlc3Qtand0LWtleS0zMi1ieXRlcy1sb25nISE=';

// LoadTestDataInitializer가 만드는 데이터
export const STORE_ID = 1;
export const MENU_IDS = [1, 2, 3, 4, 5];
export const MENU_PRICE = 18000;
export const USER_COUNT = 1000;
export const COUPON_ID = 1;