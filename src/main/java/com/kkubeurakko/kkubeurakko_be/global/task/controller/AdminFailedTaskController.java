package com.kkubeurakko.kkubeurakko_be.global.task.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.kkubeurakko.kkubeurakko_be.global.ApiResponse;
import com.kkubeurakko.kkubeurakko_be.global.task.dto.FailedTaskResponseDto;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;
import com.kkubeurakko.kkubeurakko_be.global.task.service.FailedTaskService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/admin/failed-tasks")
@Tag(name = "Failed Task API", description = "관리자 실패 작업 조회 API")
public class AdminFailedTaskController {

	private final FailedTaskService failedTaskService;

	@Operation(summary = "실패 작업 조회", description = "상태별 작업을 최신순으로 조회합니다. 기본값은 최종 실패(FAILED)로, 수동 처리 대상을 확인할 때 사용합니다.")
	@GetMapping
	public ResponseEntity<ApiResponse<List<FailedTaskResponseDto>>> getFailedTasks(
		@RequestParam(name = "status", defaultValue = "FAILED") TaskStatus status
	) {
		return ResponseEntity.ok(
			ApiResponse.success("실패 작업 조회가 완료되었습니다.", failedTaskService.findTasks(status))
		);
	}
}