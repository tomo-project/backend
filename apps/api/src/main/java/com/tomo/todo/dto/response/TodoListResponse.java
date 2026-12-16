package com.tomo.todo.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.model.TodoListItemResult;
import com.tomo.todo.service.model.TodoListResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * To-do 목록 조회 응답.
 *
 * @param todo To-do 목록
 * @param page 현재 페이지 번호
 * @param size 페이지 크기
 * @param totalElements 전체 결과 수
 */
@Schema(description = "To-do 목록 조회 응답")
public record TodoListResponse(
    @Schema(description = "To-do 목록", requiredMode = Schema.RequiredMode.REQUIRED)
        List<TodoItemResponse> todo,
    @Schema(description = "현재 페이지 번호", example = "0", requiredMode = Schema.RequiredMode.REQUIRED)
        int page,
    @Schema(description = "페이지 크기", example = "20", requiredMode = Schema.RequiredMode.REQUIRED)
        int size,
    @Schema(description = "전체 결과 수", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        long totalElements) {

  /**
   * To-do 목록을 방어적 복사하여 불변 응답으로 생성한다.
   *
   * @param todo To-do 응답 목록
   * @param page 현재 페이지 번호
   * @param size 페이지 크기
   * @param totalElements 전체 결과 수
   */
  public TodoListResponse {
    todo = List.copyOf(todo);
  }

  /**
   * 서비스 조회 결과를 HTTP 응답으로 변환한다.
   *
   * @param result To-do 목록 조회 결과
   * @return To-do 목록 조회 응답
   */
  public static TodoListResponse from(TodoListResult result) {
    List<TodoItemResponse> items = result.todos().stream().map(TodoItemResponse::from).toList();
    return new TodoListResponse(items, result.page(), result.size(), result.totalElements());
  }

  /**
   * To-do 목록 단건 응답 객체.
   *
   * @param todoId To-do ID
   * @param title 제목
   * @param name 공부 카테고리 이름
   * @param priority 우선순위
   * @param dueDate 마감일
   * @param estimatedMinutes 예상 학습시간(분)
   * @param completed 완료 여부
   * @param reminderAt 알림 시각
   */
  @Schema(description = "To-do 객체")
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record TodoItemResponse(
      @Schema(description = "To-do ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
          Long todoId,
      @Schema(
              description = "제목",
              example = "자료구조 2장 학습",
              requiredMode = Schema.RequiredMode.REQUIRED)
          String title,
      @Schema(
              description = "공부 카테고리 이름",
              example = "전공",
              requiredMode = Schema.RequiredMode.REQUIRED)
          String name,
      @Schema(description = "우선순위", example = "HIGH", requiredMode = Schema.RequiredMode.REQUIRED)
          TodoPriority priority,
      @Schema(
              description = "마감일",
              example = "2026-10-06",
              requiredMode = Schema.RequiredMode.REQUIRED)
          LocalDate dueDate,
      @Schema(
              description = "예상 학습시간(분)",
              example = "60",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int estimatedMinutes,
      @Schema(description = "완료 여부", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
          boolean completed,
      @Schema(
              description = "알림 시각 (미설정 시 null)",
              example = "2026-10-06T09:00:00Z",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          OffsetDateTime reminderAt) {

    /**
     * 단건 조회 결과를 응답 객체로 변환한다.
     *
     * @param item 단건 조회 결과
     * @return 단건 응답 객체
     */
    public static TodoItemResponse from(TodoListItemResult item) {
      return new TodoItemResponse(
          item.todoId(),
          item.title(),
          item.category(),
          item.priority(),
          item.dueDate(),
          item.estimatedMinutes(),
          item.completed(),
          item.reminderAt());
    }
  }
}
