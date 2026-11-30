package com.tomo.todo.service.model;

import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * To-do 상세 조회 결과.
 *
 * @param title 제목
 * @param category 공부 카테고리
 * @param priority 우선순위
 * @param estimatedMinutes 예상 학습시간(분)
 * @param dueDate 마감일
 * @param reminderAt 알림 시각(UTC)
 * @param completed 완료 여부
 */
public record TodoDetailResult(
    String title,
    String category,
    TodoPriority priority,
    int estimatedMinutes,
    LocalDate dueDate,
    OffsetDateTime reminderAt,
    boolean completed) {

  /**
   * 엔티티를 To-do 상세 조회 결과로 변환한다.
   *
   * @param todo 조회된 To-do 엔티티
   * @return To-do 상세 조회 결과
   */
  public static TodoDetailResult from(Todo todo) {
    OffsetDateTime utcReminderAt =
        todo.getReminderAt() == null ? null : todo.getReminderAt().atOffset(ZoneOffset.UTC);
    return new TodoDetailResult(
        todo.getTitle(),
        todo.getCategoryName(),
        todo.getPriority(),
        todo.getEstimatedMinutes(),
        todo.getDueDate(),
        utcReminderAt,
        todo.getCompletedAt() != null);
  }
}
