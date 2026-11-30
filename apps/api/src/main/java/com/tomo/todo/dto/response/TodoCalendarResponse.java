package com.tomo.todo.dto.response;

import com.tomo.todo.service.model.TodoCalendarItemResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/**
 * 캘린더 조회 응답.
 *
 * @param todo 캘린더 To-do 목록
 */
@Schema(description = "캘린더 조회 응답")
public record TodoCalendarResponse(
    @Schema(description = "To-do 목록", requiredMode = Schema.RequiredMode.REQUIRED)
        List<TodoCalendarItemResponse> todo) {

  /**
   * 캘린더 To-do 목록을 방어적 복사하여 불변 응답으로 생성한다.
   *
   * @param todo 캘린더 To-do 응답 목록
   */
  public TodoCalendarResponse {
    todo = List.copyOf(todo);
  }

  /**
   * 서비스 조회 결과를 HTTP 응답으로 변환한다.
   *
   * @param results 캘린더 To-do 목록 조회 결과
   * @return 캘린더 조회 응답
   */
  public static TodoCalendarResponse from(List<TodoCalendarItemResult> results) {
    List<TodoCalendarItemResponse> items =
        results.stream().map(TodoCalendarItemResponse::from).toList();
    return new TodoCalendarResponse(items);
  }

  /**
   * 캘린더 단건 To-do 응답 객체.
   *
   * @param todoId To-do 식별자
   * @param date 기준 날짜
   * @param title To-do 제목
   * @param isCompleted 완료 여부
   */
  @Schema(description = "캘린더 To-do 객체")
  public record TodoCalendarItemResponse(
      @Schema(description = "To-do ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
          Long todoId,
      @Schema(
              description = "기준 날짜",
              example = "2026-10-06",
              requiredMode = Schema.RequiredMode.REQUIRED)
          LocalDate date,
      @Schema(
              description = "To-do 제목",
              example = "공부공부",
              requiredMode = Schema.RequiredMode.REQUIRED)
          String title,
      @Schema(description = "완료여부", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
          boolean isCompleted) {

    /**
     * 단건 조회 결과를 응답 객체로 변환한다.
     *
     * @param item 단건 조회 결과
     * @return 단건 응답 객체
     */
    public static TodoCalendarItemResponse from(TodoCalendarItemResult item) {
      return new TodoCalendarItemResponse(
          item.todoId(), item.date(), item.title(), item.isCompleted());
    }
  }
}
