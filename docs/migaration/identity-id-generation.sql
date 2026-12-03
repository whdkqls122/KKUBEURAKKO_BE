-- 21번: ID 생성 전략을 AUTO(테이블 시퀀스)에서 IDENTITY로 전환
-- 새 버전을 배포하기 전에 운영 DB에서 한 번 실행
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