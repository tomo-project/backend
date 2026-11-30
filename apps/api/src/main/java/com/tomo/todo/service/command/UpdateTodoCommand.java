package com.tomo.todo.service.command;

import com.tomo.todo.entity.TodoPriority;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * To-do 수정 유스케이스 입력 값.
 *
 * @param userId 인증된 사용자 ID
 * @param todoId 수정할 To-do ID
 * @param title 변경할 To-do 제목 (선택)
 * @param category 변경할 공부 카테고리 이름 (선택)
 * @param priority 변경할 우선순위 (선택)
 * @param dueDate 변경할 마감일 (선택)
 * @param estimatedMinutes 변경할 예상 학습시간(분, 선택)
 * @param reminderAt 변경할 알림 시각 (선택)
 */
public record UpdateTodoCommand(
    String userId,
    Long todoId,
    String title,
    String category,
    TodoPriority priority,
    LocalDate dueDate,
    Integer estimatedMinutes,
    OffsetDateTime reminderAt) {}
