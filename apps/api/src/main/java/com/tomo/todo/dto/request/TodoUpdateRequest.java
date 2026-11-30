package com.tomo.todo.dto.request;

import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.command.UpdateTodoCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * To-do 수정 요청 DTO.
 *
 * @param title 변경할 제목
 * @param category 카테고리
 * @param priority 우선순위
 * @param dueDate 마감일
 * @param estimatedMinutes 예상 학습시간(분)
 * @param reminderAt 알림 시각
 */
@Schema(description = "To-do 수정 요청")
public record TodoUpdateRequest(
    @Schema(
            description = "변경할 제목 (선택, 앞뒤 공백 불가, 1~200자)",
            example = "자료구조 3장 학습",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @CodePointLength(min = 1, max = 200)
        String title,
    @Schema(
            description = "카테고리 (선택, 앞뒤 공백 불가, 1~100자)",
            example = "전공",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @CodePointLength(min = 1, max = 100)
        String category,
    @Schema(
            description = "우선순위 (선택, HIGH, MEDIUM, LOW)",
            example = "MEDIUM",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        TodoPriority priority,
    @Schema(
            description = "마감일 (선택, ISO 8601 날짜)",
            example = "2026-10-07",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        LocalDate dueDate,
    @Schema(
            description = "예상 학습시간(분, 선택, 1분 이상)",
            example = "90",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Positive
        Integer estimatedMinutes,
    @Schema(
            description = "알림 시각 (선택, ISO 8601 date-time)",
            example = "2026-10-07T18:00:00+09:00",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        OffsetDateTime reminderAt) {

  /**
   * 요청 DTO를 To-do 수정 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 수정할 To-do ID
   * @return To-do 수정 Command
   */
  public UpdateTodoCommand toCommand(String userId, Long todoId) {
    return new UpdateTodoCommand(
        userId, todoId, title, category, priority, dueDate, estimatedMinutes, reminderAt);
  }
}
