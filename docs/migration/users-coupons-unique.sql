-- 20번: 같은 사용자에게 같은 쿠폰이 중복 발급되지 않도록 unique 제약 추가
--
-- 운영은 ddl-auto: update인데, Hibernate는 기존 중복 데이터 때문에 제약 추가가 실패해도
-- 오류 없이 넘어가므로 중복을 정리한 뒤 직접 추가한다
--
-- 실행 순서
--   1. 이전 버전 앱을 중지한다 (쿠폰 발급 API, 설문 보상·선물 쿠폰 스케줄러를 포함한 모든 쓰기 중지)
--   2. 0번 쿼리로 진행 중인 트랜잭션이 없는지 확인한다
--   3. 1~4번을 차례로 실행한다
--   4. 5번 쿼리로 제약이 생성됐는지 확인한다
--   5. 새 버전 앱을 기동한다
--
-- 이전 버전이 실행 중이면 안 되는 이유
--   - 2번 정리와 4번 제약 추가 사이에 이전 버전이 중복을 다시 저장하면 4번이 실패한다

-- 0. 진행 중인 트랜잭션 확인 (결과가 없어야 한다)
SELECT trx_id, trx_state, trx_started, trx_mysql_thread_id
FROM information_schema.innodb_trx;

-- 1. 중복 확인
SELECT users_number, coupons_id, COUNT(*) AS issued, SUM(is_used) AS used
FROM users_coupons
GROUP BY users_number, coupons_id
HAVING COUNT(*) > 1;

-- 2. 중복 정리
--    (사용자, 쿠폰)마다 1장만 남긴다. 사용한 쿠폰이 있으면 그 쿠폰을, 없으면 가장 먼저 발급된 쿠폰을 남긴다
--    사용했거나 주문에서 참조하는 쿠폰은 지우지 않는다
DELETE uc
FROM users_coupons uc
JOIN (
    SELECT users_number,
           coupons_id,
           COALESCE(MIN(CASE WHEN is_used THEN users_coupons_id END), MIN(users_coupons_id)) AS keep_id
    FROM users_coupons
    GROUP BY users_number, coupons_id
    HAVING COUNT(*) > 1
) dup ON dup.users_number = uc.users_number AND dup.coupons_id = uc.coupons_id
WHERE uc.users_coupons_id <> dup.keep_id
  AND uc.is_used = false
  AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.users_coupons_id = uc.users_coupons_id);

-- 3. 남은 중복 확인 (결과가 없어야 한다)
--    남아 있으면 같은 쿠폰을 2장 이상 사용한 경우라 주문 내역을 보고 직접 정리한 뒤 4번을 실행한다
SELECT users_number, coupons_id, COUNT(*) AS issued
FROM users_coupons
GROUP BY users_number, coupons_id
HAVING COUNT(*) > 1;

-- 4. 제약 추가
ALTER TABLE users_coupons
    ADD CONSTRAINT uk_users_coupons_user_coupon UNIQUE (users_number, coupons_id);

-- 5. 제약 생성 확인 (users_number, coupons_id 두 줄이 나와야 한다)
SHOW INDEX FROM users_coupons WHERE Key_name = 'uk_users_coupons_user_coupon';