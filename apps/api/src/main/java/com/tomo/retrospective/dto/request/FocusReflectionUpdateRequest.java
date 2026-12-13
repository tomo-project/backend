package com.tomo.retrospective.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.service.command.UpdateFocusReflectionCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 집중 회고 수정 요청 DTO.
 *
 * <p>요청에 포함된 필드를 추적해 생략과 명시적 null을 구분한다.
 *
 * @param focusScore 변경할 집중도 점수(1~5)
 * @param distractions 변경할 방해요소 목록
 * @param otherDistraction 변경할 기타 방해요소
 * @param note 변경할 한 줄 회고
 * @param providedFields 요청 JSON에 명시된 필드 집합
 */
@Schema(description = "집중 회고 수정 요청")
@JsonDeserialize(using = FocusReflectionUpdateRequest.Deserializer.class)
public record FocusReflectionUpdateRequest(
    @Schema(
            description = "집중도 점수(1~5, 선택)",
            example = "4",
            minimum = "1",
            maximum = "5",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Min(1)
        @Max(5)
        Integer focusScore,
    @Schema(
            description =
                """
                선택한 방해요소(선택, null 또는 빈 배열 명시 시 초기화)
                - `SMARTPHONE_SNS`: 스마트폰·SNS
                - `NOISE`: 주변 소음
                - `FATIGUE`: 피로·졸림
                - `DISTRACTING_THOUGHTS`: 잡생각·걱정
                - `OTHERS_INTERRUPTION`: 타인의 방해
                - `OTHER`: 기타
                """,
            example = "[\"SMARTPHONE_SNS\", \"FATIGUE\"]",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        List<@NotNull FocusDistractionCode> distractions,
    @Schema(
            description = "기타 방해요소(선택, 최대 500자, null 또는 공백 명시 시 초기화)",
            example = "택배 도착",
            maxLength = 500,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String otherDistraction,
    @Schema(
            description = "한 줄 회고(선택, 최대 500자, null 또는 공백 명시 시 초기화)",
            example = "계획한 내용을 대부분 완료했다.",
            maxLength = 500,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String note,
    @Schema(hidden = true) @JsonIgnore Set<UpdateFocusReflectionCommand.Field> providedFields) {

  /**
   * 방해요소 목록과 요청에 명시된 필드 집합을 방어 복사해 불변으로 유지한다.
   *
   * @param focusScore 변경할 집중도 점수(1~5)
   * @param distractions 변경할 방해요소 목록
   * @param otherDistraction 변경할 기타 방해요소
   * @param note 변경할 한 줄 회고
   * @param providedFields 요청 JSON에 명시된 필드 집합
   */
  public FocusReflectionUpdateRequest {
    distractions =
        distractions == null ? null : Collections.unmodifiableList(new ArrayList<>(distractions));
    providedFields = providedFields == null ? Set.of() : Set.copyOf(providedFields);
  }

  /**
   * 요청 DTO를 집중 회고 수정 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @param recordId 수정할 집중 회고 ID
   * @return 집중 회고 수정 Command
   */
  public UpdateFocusReflectionCommand toCommand(String userId, Long recordId) {
    return new UpdateFocusReflectionCommand(
        userId, recordId, focusScore, distractions, otherDistraction, note, providedFields);
  }

  /** 집중 회고 수정 요청 JSON에서 명시된 필드와 값을 함께 역직렬화한다. */
  static final class Deserializer extends StdDeserializer<FocusReflectionUpdateRequest> {
    private static final long serialVersionUID = 1L;

    /** {@link FocusReflectionUpdateRequest} 역직렬화기를 생성한다. */
    Deserializer() {
      super(FocusReflectionUpdateRequest.class);
    }

    /**
     * JSON 객체를 읽어 필드 값과 명시된 필드 집합을 포함한 {@link FocusReflectionUpdateRequest}로 역직렬화한다.
     *
     * @param parser JSON 파서
     * @param context Jackson 역직렬화 컨텍스트
     * @return 역직렬화된 집중 회고 수정 요청 DTO
     * @throws IOException JSON 파싱 또는 필드 타입 변환에 실패한 경우
     */
    @Override
    public FocusReflectionUpdateRequest deserialize(
        JsonParser parser, DeserializationContext context) throws IOException {
      JsonNode root = context.readTree(parser);
      if (root == null || !root.isObject()) {
        return (FocusReflectionUpdateRequest)
            context.handleUnexpectedToken(FocusReflectionUpdateRequest.class, parser);
      }

      EnumSet<UpdateFocusReflectionCommand.Field> providedFields =
          EnumSet.noneOf(UpdateFocusReflectionCommand.Field.class);
      Integer focusScore =
          readStrictIntegerField(
              root,
              "focusScore",
              UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
              context,
              providedFields);
      List<FocusDistractionCode> distractions = readDistractions(root, context, providedFields);
      String otherDistraction =
          readField(
              root,
              "otherDistraction",
              UpdateFocusReflectionCommand.Field.OTHER_DISTRACTION,
              String.class,
              context,
              providedFields);
      String note =
          readField(
              root,
              "note",
              UpdateFocusReflectionCommand.Field.NOTE,
              String.class,
              context,
              providedFields);

      return new FocusReflectionUpdateRequest(
          focusScore, distractions, otherDistraction, note, providedFields);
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
        UpdateFocusReflectionCommand.Field field,
        Class<T> valueType,
        DeserializationContext context,
        EnumSet<UpdateFocusReflectionCommand.Field> providedFields)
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
        UpdateFocusReflectionCommand.Field field,
        DeserializationContext context,
        EnumSet<UpdateFocusReflectionCommand.Field> providedFields)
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

    /**
     * JSON 객체에서 방해요소 배열 속성을 읽어 명시 여부를 기록하고 {@link FocusDistractionCode} 목록으로 변환한다.
     *
     * @param root 요청 본문 루트 JSON 노드
     * @param context Jackson 역직렬화 컨텍스트
     * @param providedFields 요청에 명시된 필드를 누적할 집합
     * @return 변환된 방해요소 목록. 속성이 생략되었거나 명시적 null이면 null
     * @throws IOException 방해요소 속성이 배열이 아니거나 원소 변환에 실패한 경우
     */
    private List<FocusDistractionCode> readDistractions(
        JsonNode root,
        DeserializationContext context,
        EnumSet<UpdateFocusReflectionCommand.Field> providedFields)
        throws IOException {
      if (!root.has("distractions")) {
        return null;
      }
      providedFields.add(UpdateFocusReflectionCommand.Field.DISTRACTIONS);
      JsonNode valueNode = root.get("distractions");
      if (valueNode == null || valueNode.isNull()) {
        return null;
      }
      if (!valueNode.isArray()) {
        context.reportInputMismatch(
            FocusReflectionUpdateRequest.class, "distractions 필드는 배열이어야 합니다.");
        return null;
      }

      List<FocusDistractionCode> distractions = new ArrayList<>(valueNode.size());
      for (JsonNode element : valueNode) {
        if (element == null || element.isNull()) {
          distractions.add(null);
        } else if (!element.isTextual()) {
          context.reportInputMismatch(FocusDistractionCode.class, "distractions 원소는 문자열 코드여야 합니다.");
          return null;
        } else {
          String rawCode = element.textValue();
          try {
            distractions.add(FocusDistractionCode.valueOf(rawCode));
          } catch (IllegalArgumentException exception) {
            context.reportInputMismatch(
                FocusDistractionCode.class, "허용된 방해요소 코드 문자열이 아닙니다: %s", rawCode);
            return null;
          }
        }
      }
      return distractions;
    }
  }
}
