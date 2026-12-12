package com.tomo.todo.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.command.UpdateTodoCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Set;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * To-do 수정 요청 DTO.
 *
 * <p>요청에 포함된 필드를 추적해 생략과 명시적 null을 구분한다.
 *
 * @param title 변경할 제목
 * @param name 변경할 공부 카테고리 이름
 * @param priority 변경할 우선순위
 * @param dueDate 변경할 마감일
 * @param estimatedMinutes 변경할 예상 학습시간(분)
 * @param reminderAt 변경할 알림 시각
 * @param providedFields 요청 JSON에 명시된 필드 집합
 */
@Schema(description = "To-do 수정 요청")
@JsonDeserialize(using = TodoUpdateRequest.Deserializer.class)
public record TodoUpdateRequest(
    @Schema(
            description = "변경할 제목 (선택, 앞뒤 공백 불가, 1~200자)",
            example = "자료구조 3장 학습",
            maxLength = 200,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @CodePointLength(min = 1, max = 200)
        String title,
    @Schema(
            description = "카테고리 이름 (선택, 앞뒤 공백 불가, 1~100자)",
            example = "전공",
            maxLength = 100,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @CodePointLength(min = 1, max = 100)
        String name,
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
            minimum = "1",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Positive
        Integer estimatedMinutes,
    @Schema(
            description = "알림 시각 (선택, ISO 8601 date-time, null 명시 시 알림 해제)",
            example = "2026-10-07T18:00:00+09:00",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        OffsetDateTime reminderAt,
    @Schema(hidden = true) @JsonIgnore Set<UpdateTodoCommand.Field> providedFields) {

  /**
   * 요청에 포함된 필드 집합을 불변으로 복사한다.
   *
   * @param title 변경할 제목
   * @param name 변경할 공부 카테고리 이름
   * @param priority 변경할 우선순위
   * @param dueDate 변경할 마감일
   * @param estimatedMinutes 변경할 예상 학습시간(분)
   * @param reminderAt 변경할 알림 시각
   * @param providedFields 요청 JSON에 명시된 필드 집합
   */
  public TodoUpdateRequest {
    providedFields = providedFields == null ? Set.of() : Set.copyOf(providedFields);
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
        name,
        priority,
        dueDate,
        estimatedMinutes,
        reminderAt,
        providedFields);
  }

  /** To-do 수정 요청 JSON에서 명시된 필드와 값을 함께 역직렬화한다. */
  static final class Deserializer extends StdDeserializer<TodoUpdateRequest> {
    private static final long serialVersionUID = 1L;

    /** {@link TodoUpdateRequest} 역직렬화기를 생성한다. */
    Deserializer() {
      super(TodoUpdateRequest.class);
    }

    /**
     * JSON 객체를 읽어 필드 값과 명시된 필드 집합을 포함한 {@link TodoUpdateRequest}로 역직렬화한다.
     *
     * @param parser JSON 파서
     * @param context Jackson 역직렬화 컨텍스트
     * @return 역직렬화된 To-do 수정 요청 DTO
     * @throws IOException JSON 파싱 또는 필드 타입 변환에 실패한 경우
     */
    @Override
    public TodoUpdateRequest deserialize(JsonParser parser, DeserializationContext context)
        throws IOException {
      JsonNode root = context.readTree(parser);
      if (root == null || !root.isObject()) {
        return (TodoUpdateRequest) context.handleUnexpectedToken(TodoUpdateRequest.class, parser);
      }

      EnumSet<UpdateTodoCommand.Field> providedFields =
          EnumSet.noneOf(UpdateTodoCommand.Field.class);
      String title =
          readField(
              root, "title", UpdateTodoCommand.Field.TITLE, String.class, context, providedFields);
      String name =
          readField(
              root,
              "name",
              UpdateTodoCommand.Field.CATEGORY,
              String.class,
              context,
              providedFields);
      TodoPriority priority =
          readField(
              root,
              "priority",
              UpdateTodoCommand.Field.PRIORITY,
              TodoPriority.class,
              context,
              providedFields);
      LocalDate dueDate =
          readField(
              root,
              "dueDate",
              UpdateTodoCommand.Field.DUE_DATE,
              LocalDate.class,
              context,
              providedFields);
      Integer estimatedMinutes =
          readStrictIntegerField(
              root,
              "estimatedMinutes",
              UpdateTodoCommand.Field.ESTIMATED_MINUTES,
              context,
              providedFields);
      OffsetDateTime reminderAt =
          readField(
              root,
              "reminderAt",
              UpdateTodoCommand.Field.REMINDER_AT,
              OffsetDateTime.class,
              context,
              providedFields);

      return new TodoUpdateRequest(
          title, name, priority, dueDate, estimatedMinutes, reminderAt, providedFields);
    }

    /**
     * JSON 객체에서 지정한 속성을 읽어 명시 여부를 기록하고 대상 타입으로 변환한다.
     *
     * @param <T> 변환할 대상 타입
     * @param root 요청 본문 루트 JSON 노드
     * @param propertyName 조회할 JSON 속성 이름
     * @param field 기록할 수정 대상 필드 식별자
     * @param valueType 변환할 자바 타입
     * @param context Jackson 역직렬화 컨텍스트
     * @param providedFields 요청에 명시된 필드를 누적할 집합
     * @return 변환된 필드 값. 속성이 생략되었거나 명시적 null이면 null
     * @throws IOException 속성 값을 대상 타입으로 변환하지 못한 경우
     */
    private <T> T readField(
        JsonNode root,
        String propertyName,
        UpdateTodoCommand.Field field,
        Class<T> valueType,
        DeserializationContext context,
        EnumSet<UpdateTodoCommand.Field> providedFields)
        throws IOException {
      if (!root.has(propertyName)) {
        return null;
      }
      providedFields.add(field);
      JsonNode valueNode = root.get(propertyName);
      if (valueNode == null || valueNode.isNull()) {
        return null;
      }
      return context.readTreeAsValue(valueNode, valueType);
    }

    private Integer readStrictIntegerField(
        JsonNode root,
        String propertyName,
        UpdateTodoCommand.Field field,
        DeserializationContext context,
        EnumSet<UpdateTodoCommand.Field> providedFields)
        throws IOException {
      if (!root.has(propertyName)) {
        return null;
      }
      providedFields.add(field);
      JsonNode valueNode = root.get(propertyName);
      if (valueNode == null || valueNode.isNull()) {
        return null;
      }
      if (!valueNode.isIntegralNumber() || !valueNode.canConvertToInt()) {
        return context.reportInputMismatch(Integer.class, "%s 필드는 int32 정수여야 합니다.", propertyName);
      }
      return valueNode.intValue();
    }
  }
}
