package com.tomo.todo.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.command.CreateTodoCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * To-do 생성 요청 DTO.
 *
 * @param title To-do 제목
 * @param name 공부 카테고리 이름
 * @param priority 우선순위
 * @param dueDate 마감일
 * @param estimatedMinutes 예상 학습시간(분)
 * @param reminderAt 알림 시각
 */
@Schema(description = "To-do 생성 요청")
public record TodoCreateRequest(
    @Schema(
            description = "To-do 제목 (앞뒤 공백 불가, 1~200자)",
            example = "자료구조 2장 학습",
            maxLength = 200,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @CodePointLength(max = 200)
        String title,
    @Schema(
            description = "공부 카테고리 이름 (앞뒤 공백 불가, 1~100자)",
            example = "전공",
            maxLength = 100,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @CodePointLength(max = 100)
        String name,
    @Schema(
            description = "우선순위 (HIGH, MEDIUM, LOW)",
            example = "HIGH",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        TodoPriority priority,
    @Schema(
            description = "마감일 (ISO 8601 날짜)",
            example = "2026-10-06",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        LocalDate dueDate,
    @Schema(
            description = "예상 학습시간(분, 1분 이상)",
            example = "60",
            minimum = "1",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Positive
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        Integer estimatedMinutes,
    @Schema(
            description = "알림 시각 (선택, ISO 8601 date-time)",
            example = "2026-10-06T18:00:00+09:00",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        OffsetDateTime reminderAt) {

  /**
   * 요청 DTO를 To-do 생성 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @return To-do 생성 Command
   */
  public CreateTodoCommand toCommand(String userId) {
    return new CreateTodoCommand(
        userId, title, name, priority, dueDate, estimatedMinutes, reminderAt);
  }
}
