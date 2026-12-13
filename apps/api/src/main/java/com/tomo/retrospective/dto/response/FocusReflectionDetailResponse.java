package com.tomo.retrospective.dto.response;

import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.service.model.FocusReflectionDetailResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 집중 회고 상세 조회 응답 DTO.
 *
 * @param sessionId 집중 세션 ID
 * @param focusScore 집중도 점수(1~5)
 * @param distractions 선택한 방해요소 목록
 * @param otherDistraction 기타 방해요소
 * @param note 한 줄 회고
 */
@Schema(description = "집중 회고 상세 조회 응답")
public record FocusReflectionDetailResponse(
    @Schema(
            description = "집중 세션 ID",
            example = "session_01J9ABCDEF",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String sessionId,
    @Schema(
            description = "집중도 점수(1~5)",
            example = "4",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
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
        List<FocusDistractionCode> distractions,
    @Schema(
            description = "기타 방해요소",
            example = "택배 도착",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String otherDistraction,
    @Schema(
            description = "한 줄 회고",
            example = "계획한 내용을 대부분 완료했다.",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String note) {

  /**
   * 방해요소 목록을 방어 복사해 불변으로 유지한다.
   *
   * @param sessionId 집중 세션 ID
   * @param focusScore 집중도 점수(1~5)
   * @param distractions 선택한 방해요소 목록
   * @param otherDistraction 기타 방해요소
   * @param note 한 줄 회고
   */
  public FocusReflectionDetailResponse {
    distractions = distractions == null ? List.of() : List.copyOf(distractions);
  }

  /**
   * 서비스 상세 조회 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 집중 회고 상세 조회 결과
   * @return 집중 회고 상세 조회 응답
   */
  public static FocusReflectionDetailResponse from(FocusReflectionDetailResult result) {
    return new FocusReflectionDetailResponse(
        result.sessionId(),
        result.focusScore(),
        result.distractions(),
        result.otherDistraction(),
        result.note());
  }
}
