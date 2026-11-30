package com.tomo.todo.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.command.UpdateTodoCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * To-do 수정 요청 DTO.
 *
 * <p>요청에 포함된 필드를 추적해 생략과 명시적 null을 구분한다.
 */
@Schema(description = "To-do 수정 요청")
public class TodoUpdateRequest {
  @Schema(
      description = "변경할 제목 (선택, 앞뒤 공백 불가, 1~200자)",
      example = "자료구조 3장 학습",
      requiredMode = Schema.RequiredMode.NOT_REQUIRED)
  @CodePointLength(min = 1, max = 200)
  private String title;

  @Schema(
      description = "카테고리 (선택, 앞뒤 공백 불가, 1~100자)",
      example = "전공",
      requiredMode = Schema.RequiredMode.NOT_REQUIRED)
  @CodePointLength(min = 1, max = 100)
  private String category;

  @Schema(
      description = "우선순위 (선택, HIGH, MEDIUM, LOW)",
      example = "MEDIUM",
      requiredMode = Schema.RequiredMode.NOT_REQUIRED)
  private TodoPriority priority;

  @Schema(
      description = "마감일 (선택, ISO 8601 날짜)",
      example = "2026-10-07",
      requiredMode = Schema.RequiredMode.NOT_REQUIRED)
  private LocalDate dueDate;

  @Schema(
      description = "예상 학습시간(분, 선택, 1분 이상)",
      example = "90",
      requiredMode = Schema.RequiredMode.NOT_REQUIRED)
  @Positive
  private Integer estimatedMinutes;

  @Schema(
      description = "알림 시각 (선택, ISO 8601 date-time, null 명시 시 알림 해제)",
      example = "2026-10-07T18:00:00+09:00",
      requiredMode = Schema.RequiredMode.NOT_REQUIRED)
  private OffsetDateTime reminderAt;

  private final EnumSet<UpdateTodoCommand.Field> providedFields =
      EnumSet.noneOf(UpdateTodoCommand.Field.class);

  /** Jackson이 요청 본문을 역직렬화할 때 사용한다. */
  public TodoUpdateRequest() {}

  /**
   * 제목 값을 설정하고 요청 필드로 표시한다.
   *
   * @param title 변경할 제목
   */
  @JsonSetter(value = "title", nulls = Nulls.SET)
  public void setTitle(String title) {
    this.title = title;
    providedFields.add(UpdateTodoCommand.Field.TITLE);
  }

  /**
   * 카테고리 값을 설정하고 요청 필드로 표시한다.
   *
   * @param category 변경할 카테고리
   */
  @JsonSetter(value = "category", nulls = Nulls.SET)
  public void setCategory(String category) {
    this.category = category;
    providedFields.add(UpdateTodoCommand.Field.CATEGORY);
  }

  /**
   * 우선순위 값을 설정하고 요청 필드로 표시한다.
   *
   * @param priority 변경할 우선순위
   */
  @JsonSetter(value = "priority", nulls = Nulls.SET)
  public void setPriority(TodoPriority priority) {
    this.priority = priority;
    providedFields.add(UpdateTodoCommand.Field.PRIORITY);
  }

  /**
   * 마감일 값을 설정하고 요청 필드로 표시한다.
   *
   * @param dueDate 변경할 마감일
   */
  @JsonSetter(value = "dueDate", nulls = Nulls.SET)
  public void setDueDate(LocalDate dueDate) {
    this.dueDate = dueDate;
    providedFields.add(UpdateTodoCommand.Field.DUE_DATE);
  }

  /**
   * 예상 학습시간 값을 설정하고 요청 필드로 표시한다.
   *
   * @param estimatedMinutes 변경할 예상 학습시간(분)
   */
  @JsonSetter(value = "estimatedMinutes", nulls = Nulls.SET)
  public void setEstimatedMinutes(Integer estimatedMinutes) {
    this.estimatedMinutes = estimatedMinutes;
    providedFields.add(UpdateTodoCommand.Field.ESTIMATED_MINUTES);
  }

  /**
   * 알림 시각 값을 설정하고 요청 필드로 표시한다.
   *
   * @param reminderAt 변경할 알림 시각
   */
  @JsonSetter(value = "reminderAt", nulls = Nulls.SET)
  public void setReminderAt(OffsetDateTime reminderAt) {
    this.reminderAt = reminderAt;
    providedFields.add(UpdateTodoCommand.Field.REMINDER_AT);
  }

  /**
   * 요청 DTO를 To-do 수정 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 수정할 To-do ID
   * @return To-do 수정 Command
   */
  public UpdateTodoCommand toCommand(String userId, Long todoId) {
    return new UpdateTodoCommand(
        userId,
        todoId,
        title,
        category,
        priority,
        dueDate,
        estimatedMinutes,
        reminderAt,
        providedFields);
  }
}
