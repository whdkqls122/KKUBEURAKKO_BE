-- 21번: ID 생성 전략을 AUTO(테이블 시퀀스)에서 IDENTITY로 전환
--
-- 실행 순서
--   1. 이전 버전 앱을 중지한다 (모든 인스턴스와 스케줄러 포함)
--   2. 이 스크립트를 실행한다
--   3. 새 버전 앱을 기동한다
--
-- 이전 버전이 실행 중이면 안 되는 이유
--   - 이전 버전은 *_seq 테이블로 ID를 받으므로, 삭제 후 ID를 받지 못해 저장 요청이 실패한다
--   - 이전 버전이 미리 받아 둔 ID 범위와 새 버전의 AUTO_INCREMENT 값이 겹쳐 중복 키 오류가 날 수 있다
--
-- AUTO_INCREMENT 시작값은 MySQL이 각 테이블의 최대 ID + 1로 자동으로 맞춤

SET FOREIGN_KEY_CHECKS = 0;

ALTER TABLE cart MODIFY cart_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE cart_item MODIFY cart_item_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE cart_item_option MODIFY cart_item_option_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE order_items MODIFY order_items_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE order_items_options MODIFY order_items_options_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE payments MODIFY payments_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE sales MODIFY sales_id BIGINT NOT NULL AUTO_INCREMENT;
ALTER TABLE failed_task MODIFY id BIGINT NOT NULL AUTO_INCREMENT;

SET FOREIGN_KEY_CHECKS = 1;

DROP TABLE IF EXISTS
    cart_seq,
    cart_item_seq,
    cart_item_option_seq,
    order_items_seq,
    order_items_options_seq,
    payments_seq,
    sales_seq,
    failed_task_seq;