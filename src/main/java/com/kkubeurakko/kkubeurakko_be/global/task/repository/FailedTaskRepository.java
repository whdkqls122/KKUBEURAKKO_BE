package com.kkubeurakko.kkubeurakko_be.global.task.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.kkubeurakko.kkubeurakko_be.global.task.entity.FailedTask;
import com.kkubeurakko.kkubeurakko_be.global.task.entity.TaskStatus;

public interface FailedTaskRepository extends JpaRepository<FailedTask, Long> {

	// 다음 시도 시각이 지났거나 아직 정해지지 않은(이전에 저장된) 작업
	@Query("""
		select t from FailedTask t
		where t.taskStatus = :status
		  and (t.nextRetryAt is null or t.nextRetryAt <= :now)
		order by t.id
		""")
	List<FailedTask> findRetryableTasks(@Param("status") TaskStatus status, @Param("now") LocalDateTime now);

	List<FailedTask> findByTaskStatusOrderByIdDesc(TaskStatus taskStatus);
}