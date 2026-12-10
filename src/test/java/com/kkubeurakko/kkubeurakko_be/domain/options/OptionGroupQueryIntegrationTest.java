package com.kkubeurakko.kkubeurakko_be.domain.options;

import static org.assertj.core.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.kkubeurakko.kkubeurakko_be.domain.options.dto.OptionGroupResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.options.dto.OptionResponseDto;
import com.kkubeurakko.kkubeurakko_be.domain.options.entity.OptionGroupType;
import com.kkubeurakko.kkubeurakko_be.domain.options.entity.OptionGroups;
import com.kkubeurakko.kkubeurakko_be.domain.options.entity.OptionStatus;
import com.kkubeurakko.kkubeurakko_be.domain.options.entity.Options;
import com.kkubeurakko.kkubeurakko_be.domain.options.repository.OptionGroupRepository;
import com.kkubeurakko.kkubeurakko_be.domain.options.service.OptionGroupService;
import com.kkubeurakko.kkubeurakko_be.support.IntegrationTestSupport;

/**
 * 요청 범위의 영속성 컨텍스트(OSIV) 없이 옵션 그룹 조회가 옵션 목록까지 반환하는지 검증
 * 서비스를 직접 호출해 웹 요청이 없으므로 OSIV를 끈 상태와 같음
 */
class OptionGroupQueryIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private OptionGroupService optionGroupService;
	@Autowired
	private OptionGroupRepository optionGroupRepository;

	// 판매 중 옵션 1개와 삭제된 옵션 1개를 가진 옵션 그룹을 저장
	private OptionGroups saveGroupWithOptions() {
		OptionGroups group = OptionGroups.builder()
			.name("통합 테스트 옵션 그룹")
			.required(true)
			.optionGroupType(OptionGroupType.SINGLE)
			.optionStatus(OptionStatus.ON_SALE)
			.selectedNum(1)
			.build();
		group.getOptions().add(Options.builder()
			.name("순한맛")
			.price(0)
			.optionStatus(OptionStatus.ON_SALE)
			.optionGroup(group)
			.build());
		group.getOptions().add(Options.builder()
			.name("삭제된 맛")
			.price(500)
			.optionStatus(OptionStatus.DELETED)
			.optionGroup(group)
			.build());
		return optionGroupRepository.save(group);
	}

	@Test
	@DisplayName("옵션 그룹 단건 조회는 트랜잭션 안에서 삭제되지 않은 옵션 목록까지 반환한다")
	void getOptionGroup_returnsOptions() {
		// given
		OptionGroups group = saveGroupWithOptions();

		// when
		OptionGroupResponseDto response = optionGroupService.getOptionGroup(group.getId());

		// then
		assertThat(response.options())
			.extracting(OptionResponseDto::name)
			.containsExactly("순한맛");
	}

	@Test
	@DisplayName("옵션 그룹 전체 조회는 트랜잭션 안에서 각 그룹의 옵션 목록까지 반환한다")
	void getAllOptionGroups_returnsOptions() {
		// given
		OptionGroups group = saveGroupWithOptions();

		// when
		List<OptionGroupResponseDto> responses = optionGroupService.getAllOptionGroups();

		// then: 다른 테스트가 만든 그룹도 같은 DB에 있으므로 저장한 그룹만 확인
		OptionGroupResponseDto response = responses.stream()
			.filter(r -> r.id().equals(group.getId()))
			.findFirst()
			.orElseThrow();
		assertThat(response.options())
			.extracting(OptionResponseDto::name)
			.containsExactly("순한맛");
	}
}