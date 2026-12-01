package com.tomo.focus.dto.response;

import com.tomo.focus.service.model.FocusSessionResult;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 집중 세션 시작 응답 DTO.
 *
 * @param sessionId 집중 세션 ID
 */
@Schema(description = "집중 세션 시작 응답")
public record FocusSessionStartResponse(
    @Schema(
            description = "집중 세션 ID",
            example = "session_01J9ABCDEF",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String sessionId) {

  /**
   * 서비스 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 집중 세션 시작 결과
   * @return 집중 세션 시작 응답
   */
  public static FocusSessionStartResponse from(FocusSessionResult result) {
    return new FocusSessionStartResponse(result.sessionId());
  }
}
