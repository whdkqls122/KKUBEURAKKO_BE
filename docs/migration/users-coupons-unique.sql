-- 20번: 같은 사용자에게 같은 쿠폰이 중복 발급되지 않도록 unique 제약 추가
--
-- 운영은 ddl-auto: update인데, Hibernate는 기존 중복 데이터 때문에 제약 추가가 실패해도
-- 오류 없이 넘어가므로 중복을 정리한 뒤 직접 추가한다
--
-- 실행 순서
--   1. 새 버전 배포 전에 아래 1~4를 차례로 실행한다
--   2. 2번과 4번 사이에 새 중복이 생기지 않도록 주문이 적은 시간에 실행한다
--   3. 새 버전 앱을 배포한다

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
--    남아 있으면 같은 쿠폰을 2장 이상 사용한 경우라 주문 내역을 보고 직접 정리한다
SELECT users_number, coupons_id, COUNT(*) AS issued
FROM users_coupons
GROUP BY users_number, coupons_id
HAVING COUNT(*) > 1;

-- 4. 제약 추가
ALTER TABLE users_coupons
    ADD CONSTRAINT uk_users_coupons_user_coupon UNIQUE (users_number, coupons_id);