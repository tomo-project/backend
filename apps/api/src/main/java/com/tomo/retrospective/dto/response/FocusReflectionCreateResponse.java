package com.tomo.retrospective.dto.response;

import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 집중 회고 작성 응답 DTO.
 *
 * @param recordId 기록 ID
 */
@Schema(description = "집중 회고 작성 응답")
public record FocusReflectionCreateResponse(
    @Schema(description = "기록 ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
        Long recordId) {

  /**
   * 서비스 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 집중 회고 작성 결과
   * @return 집중 회고 작성 응답
   */
  public static FocusReflectionCreateResponse from(FocusReflectionCreateResult result) {
    return new FocusReflectionCreateResponse(result.recordId());
  }
}
