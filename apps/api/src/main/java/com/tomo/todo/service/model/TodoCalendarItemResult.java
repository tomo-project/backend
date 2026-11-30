package com.tomo.todo.service.model;

import com.tomo.todo.entity.Todo;
import java.time.LocalDate;

/**
 * 캘린더 조회 단건 결과.
 *
 * @param todoId To-do 식별자
 * @param date 기준 날짜(마감일)
 * @param title To-do 제목
 * @param isCompleted 완료 여부
 */
public record TodoCalendarItemResult(
    Long todoId, LocalDate date, String title, boolean isCompleted) {

  /**
   * 엔티티를 캘린더 조회 단건 결과로 변환한다.
   *
   * @param todo 조회된 To-do 엔티티
   * @return 캘린더 조회 단건 결과
   */
  public static TodoCalendarItemResult from(Todo todo) {
    return new TodoCalendarItemResult(
        todo.getId(), todo.getDueDate(), todo.getTitle(), todo.getCompletedAt() != null);
  }
}
