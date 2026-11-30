package com.tomo.todo.service.command;

import com.tomo.todo.entity.TodoPriority;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Set;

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
 * @param providedFields 요청에 포함된 필드
 */
public record UpdateTodoCommand(
    String userId,
    Long todoId,
    String title,
    String category,
    TodoPriority priority,
    LocalDate dueDate,
    Integer estimatedMinutes,
    OffsetDateTime reminderAt,
    Set<Field> providedFields) {

  /** 수정 가능한 필드. */
  public enum Field {
    TITLE,
    CATEGORY,
    PRIORITY,
    DUE_DATE,
    ESTIMATED_MINUTES,
    REMINDER_AT
  }

  /**
   * 각 수정 필드의 요청 여부를 포함해 To-do 수정 Command를 만든다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 수정할 To-do ID
   * @param title 변경할 To-do 제목
   * @param category 변경할 공부 카테고리 이름
   * @param priority 변경할 우선순위
   * @param dueDate 변경할 마감일
   * @param estimatedMinutes 변경할 예상 학습시간(분)
   * @param reminderAt 변경할 알림 시각
   * @param providedFields 요청에 포함된 필드
   */
  public UpdateTodoCommand {
    providedFields = Set.copyOf(providedFields);
  }

  /**
   * 값이 null이 아닌 인자를 요청에 포함된 필드로 간주해 Command를 만든다.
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
  public UpdateTodoCommand(
      String userId,
      Long todoId,
      String title,
      String category,
      TodoPriority priority,
      LocalDate dueDate,
      Integer estimatedMinutes,
      OffsetDateTime reminderAt) {
    this(
        userId,
        todoId,
        title,
        category,
        priority,
        dueDate,
        estimatedMinutes,
        reminderAt,
        fieldsWithValues(title, category, priority, dueDate, estimatedMinutes, reminderAt));
  }

  private static Set<Field> fieldsWithValues(
      String title,
      String category,
      TodoPriority priority,
      LocalDate dueDate,
      Integer estimatedMinutes,
      OffsetDateTime reminderAt) {
    EnumSet<Field> fields = EnumSet.noneOf(Field.class);
    if (title != null) {
      fields.add(Field.TITLE);
    }
    if (category != null) {
      fields.add(Field.CATEGORY);
    }
    if (priority != null) {
      fields.add(Field.PRIORITY);
    }
    if (dueDate != null) {
      fields.add(Field.DUE_DATE);
    }
    if (estimatedMinutes != null) {
      fields.add(Field.ESTIMATED_MINUTES);
    }
    if (reminderAt != null) {
      fields.add(Field.REMINDER_AT);
    }
    return fields;
  }
}
