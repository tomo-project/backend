package com.tomo.todo.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.model.TodoDetailResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * To-do 상세 조회 응답.
 *
 * @param title 제목
 * @param category 공부 카테고리
 * @param priority 우선순위
 * @param estimatedMinutes 예상시간
 * @param dueDate 마감일
 * @param reminderAt 알림 시각
 * @param completed 완료 여부
 */
@Schema(description = "To-do 상세 조회 응답")
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TodoDetailResponse(
    @Schema(description = "제목", example = "자료구조 2장 학습", requiredMode = Schema.RequiredMode.REQUIRED)
        String title,
    @Schema(description = "공부 카테고리", example = "전공", requiredMode = Schema.RequiredMode.REQUIRED)
        String category,
    @Schema(description = "우선순위", example = "HIGH", requiredMode = Schema.RequiredMode.REQUIRED)
        TodoPriority priority,
    @Schema(description = "예상시간", example = "60", requiredMode = Schema.RequiredMode.REQUIRED)
        int estimatedMinutes,
    @Schema(
            description = "마감일",
            example = "2026-10-06",
            requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDate dueDate,
    @Schema(
            description = "알림 시각 (미설정 시 null)",
            example = "2026-10-06T18:00:00+09:00",
            nullable = true,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        OffsetDateTime reminderAt,
    @Schema(description = "완료 여부", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
        boolean completed) {

  /**
   * 상세 조회 서비스 결과를 HTTP 응답으로 변환한다.
   *
   * @param result To-do 상세 조회 결과
   * @return To-do 상세 조회 응답
   */
  public static TodoDetailResponse from(TodoDetailResult result) {
    return new TodoDetailResponse(
        result.title(),
        result.category(),
        result.priority(),
        result.estimatedMinutes(),
        result.dueDate(),
        result.reminderAt(),
        result.completed());
  }
}
