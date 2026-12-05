-- 20번: 같은 사용자에게 같은 쿠폰이 중복 발급되지 않도록 unique 제약 추가
--
-- 운영은 ddl-auto: update인데, Hibernate는 기존 중복 데이터 때문에 제약 추가가 실패해도
-- 오류 없이 넘어가므로 중복을 정리한 뒤 직접 추가한다
--
-- 실행 순서
--   1. 이전 버전 앱을 중지한다 (쿠폰 발급 API, 설문 보상·선물 쿠폰 스케줄러를 포함한 모든 쓰기 중지)
--   2. 0번 쿼리로 진행 중인 트랜잭션이 없는지 확인한다
--   3. 1~9번을 차례로 실행한다. 3~7번은 한 트랜잭션이라 중간에 실패하면 ROLLBACK 후 원인을 확인한다
--   4. 10번 쿼리로 제약이 생성됐는지 확인한다
--   5. 새 버전 앱을 기동한다
--
-- 이전 버전이 실행 중이면 안 되는 이유
--   - 정리와 제약 추가 사이에 이전 버전이 중복을 다시 저장하면 제약 추가가 실패한다
--
-- 중복 정리 정책
--   - (사용자, 쿠폰)마다 1장만 남긴다. 주문이 참조하는 쿠폰 → 사용한 쿠폰 → 가장 먼저 발급된 쿠폰 순으로 남길 쿠폰을 고른다
--   - 나머지는 지우기 전에 users_coupons_duplicate_archive에 원본을, users_coupons_duplicate_archive_orders에
--     참조하던 주문을 주문마다 한 줄씩 보관한다 (주문 수와 관계없이 잘리지 않도록 목록 문자열로 합치지 않는다)
--   - 나머지를 참조하던 주문은 남긴 쿠폰을 참조하도록 옮기고, 묶음 중 하나라도 사용했으면 남긴 쿠폰을 사용 처리한다
--   - 쿠폰 수량은 발급할 때마다 1씩 차감되므로(일반 발급·설문 보상·선물 쿠폰 모두), 사용하지 않았고
--     주문도 참조하지 않는 중복만큼 되돌린다. 이미 할인에 쓰인 중복은 되돌리지 않는다

-- 0. 진행 중인 트랜잭션 확인 (결과가 없어야 한다)
SELECT trx_id, trx_state, trx_started, trx_mysql_thread_id
FROM information_schema.innodb_trx;

-- 1. 중복 확인
SELECT uc.users_number,
       uc.coupons_id,
       COUNT(*) AS issued,
       SUM(uc.is_used) AS used,
       SUM(EXISTS (SELECT 1 FROM orders o WHERE o.users_coupons_id = uc.users_coupons_id)) AS referenced
FROM users_coupons uc
GROUP BY uc.users_number, uc.coupons_id
HAVING COUNT(*) > 1;

-- 2. 정리한 중복을 보관할 테이블 (DDL은 트랜잭션을 커밋하므로 트랜잭션 밖에서 만든다)
CREATE TABLE IF NOT EXISTS users_coupons_duplicate_archive (
                                                               users_coupons_id      BIGINT       NOT NULL PRIMARY KEY,
                                                               kept_users_coupons_id BIGINT       NOT NULL,
                                                               users_number          VARCHAR(255) NOT NULL,
    coupons_id            BIGINT       NOT NULL,
    coupons_number        VARCHAR(19)  NOT NULL,
    is_used               BOOLEAN      NOT NULL,
    archived_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
    );

-- 지운 쿠폰을 참조하던 주문 (주문마다 한 줄)
CREATE TABLE IF NOT EXISTS users_coupons_duplicate_archive_orders (
                                                                      users_coupons_id BIGINT NOT NULL,
                                                                      orders_id        BIGINT NOT NULL,
                                                                      PRIMARY KEY (users_coupons_id, orders_id)
    );

START TRANSACTION;

-- 3. 정리 대상 계산
--    dup_rows: 중복 묶음에 속한 쿠폰과 주문 참조 여부
--    dup_keep: 묶음마다 남길 쿠폰과 묶음 중 사용 여부
--    dup_extra: 지울 쿠폰
CREATE TEMPORARY TABLE dup_rows AS
SELECT uc.users_coupons_id,
       uc.users_number,
       uc.coupons_id,
       uc.is_used + 0 AS is_used,
       EXISTS (SELECT 1 FROM orders o WHERE o.users_coupons_id = uc.users_coupons_id) AS referenced
FROM users_coupons uc
         JOIN (
    SELECT users_number, coupons_id
    FROM users_coupons
    GROUP BY users_number, coupons_id
    HAVING COUNT(*) > 1
) dup ON dup.users_number = uc.users_number AND dup.coupons_id = uc.coupons_id;

CREATE TEMPORARY TABLE dup_keep AS
SELECT users_number,
       coupons_id,
       COALESCE(
               MIN(CASE WHEN referenced = 1 THEN users_coupons_id END),
               MIN(CASE WHEN is_used = 1 THEN users_coupons_id END),
               MIN(users_coupons_id)
       ) AS keep_id,
       MAX(is_used) AS any_used
FROM dup_rows
GROUP BY users_number, coupons_id;

CREATE TEMPORARY TABLE dup_extra AS
SELECT r.users_coupons_id, r.coupons_id, r.is_used, r.referenced, k.keep_id
FROM dup_rows r
         JOIN dup_keep k ON k.users_number = r.users_number AND k.coupons_id = r.coupons_id
WHERE r.users_coupons_id <> k.keep_id;

-- 4. 지울 쿠폰과 그 쿠폰을 참조하던 주문을 원본 그대로 보관
INSERT INTO users_coupons_duplicate_archive
(users_coupons_id, kept_users_coupons_id, users_number, coupons_id, coupons_number, is_used)
SELECT uc.users_coupons_id,
       e.keep_id,
       uc.users_number,
       uc.coupons_id,
       uc.coupons_number,
       uc.is_used + 0
FROM users_coupons uc
         JOIN dup_extra e ON e.users_coupons_id = uc.users_coupons_id;

INSERT INTO users_coupons_duplicate_archive_orders (users_coupons_id, orders_id)
SELECT o.users_coupons_id, o.orders_id
FROM orders o
         JOIN dup_extra e ON e.users_coupons_id = o.users_coupons_id;

-- 5. 지울 쿠폰을 참조하던 주문은 남긴 쿠폰을 참조하도록 옮기고, 묶음 중 하나라도 사용했으면 남긴 쿠폰을 사용 처리
UPDATE orders o
    JOIN dup_extra e ON e.users_coupons_id = o.users_coupons_id
    SET o.users_coupons_id = e.keep_id;

UPDATE users_coupons uc
    JOIN dup_keep k ON k.keep_id = uc.users_coupons_id
    SET uc.is_used = TRUE
WHERE k.any_used = 1;

-- 6. 사용하지 않았고 주문도 참조하지 않는 중복만큼 쿠폰 수량 복구
--    수량이 0이라 소진(EXHAUSTED)됐던 쿠폰은 유효기간이 남아 있으면 다시 발급 가능(OFFER)으로 되돌린다
--    유효기간은 앱(만료 스케줄러)과 같은 한국 날짜로 비교한다. DB 세션 시간대가 UTC여도 결과가 같도록
--    UTC 시각에 +09:00을 더해 날짜를 구한다 (한국은 서머타임이 없어 고정 오프셋으로 충분하고,
--    'Asia/Seoul' 같은 이름은 DB에 시간대 테이블이 없으면 NULL이 되므로 쓰지 않는다)
--    여러 테이블 UPDATE는 SET 순서가 보장되지 않아 상태와 수량을 나눠서 바꾼다
UPDATE coupons c
    JOIN (
    SELECT coupons_id
    FROM dup_extra
    WHERE is_used = 0 AND referenced = 0
    GROUP BY coupons_id
    ) r ON r.coupons_id = c.coupons_id
    SET c.status = 'OFFER'
WHERE c.status = 'EXHAUSTED'
  AND c.quantity = 0
  AND c.valid_until >= DATE(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+09:00'));

UPDATE coupons c
    JOIN (
    SELECT coupons_id, COUNT(*) AS restored
    FROM dup_extra
    WHERE is_used = 0 AND referenced = 0
    GROUP BY coupons_id
    ) r ON r.coupons_id = c.coupons_id
    SET c.quantity = c.quantity + r.restored;

-- 7. 중복 삭제
DELETE uc
FROM users_coupons uc
JOIN dup_extra e ON e.users_coupons_id = uc.users_coupons_id;

-- 8. 남은 중복 확인 (결과가 없어야 한다). 결과가 있으면 ROLLBACK 후 원인을 확인한다
SELECT users_number, coupons_id, COUNT(*) AS issued
FROM users_coupons
GROUP BY users_number, coupons_id
HAVING COUNT(*) > 1;

COMMIT;

DROP TEMPORARY TABLE dup_extra, dup_keep, dup_rows;

-- 9. 제약 추가
ALTER TABLE users_coupons
    ADD CONSTRAINT uk_users_coupons_user_coupon UNIQUE (users_number, coupons_id);

-- 10. 제약 생성 확인 (users_number, coupons_id 두 줄이 나와야 한다)
SHOW INDEX FROM users_coupons WHERE Key_name = 'uk_users_coupons_user_coupon';