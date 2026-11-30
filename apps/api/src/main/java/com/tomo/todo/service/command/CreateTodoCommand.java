package com.tomo.todo.service.command;

import com.tomo.todo.entity.TodoPriority;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * To-do 생성 요청을 서비스 계층으로 전달하는 Command.
 *
 * @param userId 인증된 사용자 ID
 * @param title To-do 제목
 * @param category 공부 카테고리 이름
 * @param priority 우선순위
 * @param dueDate 마감일
 * @param estimatedMinutes 예상 학습시간(분)
 * @param reminderAt 선택 알림 시각(ISO 8601 오프셋 포함, 미설정 시 null)
 */
public record CreateTodoCommand(
    String userId,
    String title,
    String category,
    TodoPriority priority,
    LocalDate dueDate,
    Integer estimatedMinutes,
    OffsetDateTime reminderAt) {}
