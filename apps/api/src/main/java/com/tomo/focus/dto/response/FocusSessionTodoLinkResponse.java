package com.tomo.focus.dto.response;

import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/**
 * 집중 세션 To-do 연결 응답 DTO.
 *
 * @param sessionId 집중 세션 ID
 * @param status 처리 후 상태
 * @param focusMinutes 설정 집중시간(분)
 * @param breakMinutes 설정 휴식시간(분)
 * @param repeatCount 반복 횟수
 * @param startedAt 시작 시각(UTC)
 */
@Schema(description = "집중 세션 To-do 연결 응답")
public record FocusSessionTodoLinkResponse(
    @Schema(
            description = "집중 세션 ID",
            example = "session_01J9ABCDEF",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String sessionId,
    @Schema(
            description = "처리 후 상태",
            example = "FOCUSING",
            requiredMode = Schema.RequiredMode.REQUIRED)
        FocusSessionStatus status,
    @Schema(description = "설정 집중시간(분)", example = "25", requiredMode = Schema.RequiredMode.REQUIRED)
        int focusMinutes,
    @Schema(description = "설정 휴식시간(분)", example = "5", requiredMode = Schema.RequiredMode.REQUIRED)
        int breakMinutes,
    @Schema(description = "반복 횟수", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
        int repeatCount,
    @Schema(
            description = "시작 시각(UTC)",
            example = "2026-10-06T01:00:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
        OffsetDateTime startedAt) {

  /**
   * 서비스 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 집중 세션 To-do 연결 결과
   * @return 집중 세션 To-do 연결 응답
   */
  public static FocusSessionTodoLinkResponse from(FocusSessionTodoLinkResult result) {
    return new FocusSessionTodoLinkResponse(
        result.sessionId(),
        result.status(),
        result.focusMinutes(),
        result.breakMinutes(),
        result.repeatCount(),
        result.startedAt());
  }
}
