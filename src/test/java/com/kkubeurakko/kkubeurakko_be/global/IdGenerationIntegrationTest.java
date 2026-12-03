package com.kkubeurakko.kkubeurakko_be.global;

import static org.assertj.core.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.kkubeurakko.kkubeurakko_be.support.IntegrationTestSupport;

/**
 * ID 생성 전략을 실제 MySQL 스키마로 검증
 * AUTO(테이블 시퀀스)는 ID 묶음을 받을 때 커넥션을 하나 더 빌려, 동시 요청이 풀 크기 이상이면 교착된다
 */
class IdGenerationIntegrationTest extends IntegrationTestSupport {

	// AUTO에서 IDENTITY로 바꾼 엔티티의 테이블
	private static final List<String> IDENTITY_TABLES = List.of(
		"cart", "cart_item", "cart_item_option",
		"order_items", "order_items_options",
		"payments", "sales", "failed_task"
	);

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	@DisplayName("ID 생성 전략을 바꾼 테이블은 모두 AUTO_INCREMENT 기본 키를 사용한다")
	void primaryKeysUseAutoIncrement() {
		// when
		List<String> autoIncrementTables = jdbcTemplate.queryForList("""
			SELECT LOWER(TABLE_NAME)
			FROM information_schema.COLUMNS
			WHERE TABLE_SCHEMA = DATABASE()
			  AND COLUMN_KEY = 'PRI'
			  AND EXTRA LIKE '%auto_increment%'
			""", String.class);

		// then
		assertThat(autoIncrementTables).containsAll(IDENTITY_TABLES);
	}

	@Test
	@DisplayName("테이블 기반 시퀀스(*_seq)를 만들지 않는다")
	void noSequenceTables() {
		// when
		List<String> sequenceTables = jdbcTemplate.queryForList("""
			SELECT TABLE_NAME
			FROM information_schema.TABLES
			WHERE TABLE_SCHEMA = DATABASE()
			  AND TABLE_NAME LIKE '%\\_seq'
			""", String.class);

		// then
		assertThat(sequenceTables).isEmpty();
	}
}