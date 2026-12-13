package com.tomo.retrospective.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.service.command.CreateFocusReflectionCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 집중 회고 작성 요청 DTO.
 *
 * @param focusScore 집중도 점수(1~5)
 * @param distractions 선택한 방해요소 목록
 * @param otherDistraction 기타 방해요소
 * @param note 한 줄 회고
 */
@Schema(description = "집중 회고 작성 요청")
public record FocusReflectionCreateRequest(
    @Schema(
            description = "집중도 점수(1~5)",
            example = "4",
            minimum = "1",
            maximum = "5",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Min(1)
        @Max(5)
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        Integer focusScore,
    @Schema(
            description =
                """
                선택한 방해요소 목록
                - `SMARTPHONE_SNS`: 스마트폰·SNS
                - `NOISE`: 주변 소음
                - `FATIGUE`: 피로·졸림
                - `DISTRACTING_THOUGHTS`: 잡생각·걱정
                - `OTHERS_INTERRUPTION`: 타인의 방해
                - `OTHER`: 기타
                """,
            example = "[\"SMARTPHONE_SNS\", \"FATIGUE\"]",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonDeserialize(contentUsing = StrictFocusDistractionCodeDeserializer.class)
        List<@NotNull FocusDistractionCode> distractions,
    @Schema(
            description = "기타 방해요소",
            example = "택배 도착",
            maxLength = 500,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String otherDistraction,
    @Schema(
            description = "한 줄 회고",
            example = "계획한 내용을 대부분 완료했다.",
            maxLength = 500,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String note) {

  /**
   * 방해요소 목록을 방어 복사해 불변으로 유지한다.
   *
   * @param focusScore 집중도 점수(1~5)
   * @param distractions 선택한 방해요소 목록
   * @param otherDistraction 기타 방해요소
   * @param note 한 줄 회고
   */
  public FocusReflectionCreateRequest {
    distractions =
        distractions == null ? null : Collections.unmodifiableList(new ArrayList<>(distractions));
  }

  /**
   * 요청 DTO를 집중 회고 작성 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @return 집중 회고 작성 Command
   */
  public CreateFocusReflectionCommand toCommand(String userId, String sessionId) {
    return new CreateFocusReflectionCommand(
        userId, sessionId, focusScore, distractions, otherDistraction, note);
  }
}
