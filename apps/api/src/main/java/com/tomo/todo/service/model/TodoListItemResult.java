package com.tomo.todo.service.model;

import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * To-do 목록 조회 단건 결과.
 *
 * @param todoId To-do ID
 * @param title 제목
 * @param category 공부 카테고리
 * @param priority 우선순위
 * @param dueDate 마감일
 * @param estimatedMinutes 예상 학습시간(분)
 * @param completed 완료 여부
 * @param reminderAt 알림 시각(UTC)
 */
public record TodoListItemResult(
    Long todoId,
    String title,
    String category,
    TodoPriority priority,
    LocalDate dueDate,
    int estimatedMinutes,
    boolean completed,
    OffsetDateTime reminderAt) {

  /**
   * 엔티티를 To-do 목록 단건 결과로 변환한다.
   *
   * @param todo 조회된 To-do 엔티티
   * @return To-do 목록 단건 결과
   */
  public static TodoListItemResult from(Todo todo) {
    OffsetDateTime utcReminderAt =
        todo.getReminderAt() == null ? null : todo.getReminderAt().atOffset(ZoneOffset.UTC);
    return new TodoListItemResult(
        todo.getId(),
        todo.getTitle(),
        todo.getCategoryName(),
        todo.getPriority(),
        todo.getDueDate(),
        todo.getEstimatedMinutes(),
        todo.getCompletedAt() != null,
        utcReminderAt);
  }
}
