package com.tomo.focus.dto.response;

import com.tomo.focus.entity.FocusSessionAction;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.model.FocusSessionStatusChangeResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/**
 * 집중 세션 상태 변경 응답 DTO.
 *
 * @param sessionId 집중 세션 ID
 * @param previousStatus 변경 전 상태
 * @param status 변경 후 상태
 * @param action 처리된 사용자 요청 동작
 * @param changedAt 상태 변경 시각
 * @param serverTime 응답 시점의 서버 시각
 * @param currentCycle 현재 회차
 * @param totalCycles 전체 회차
 * @param remainingCycles 미완료 회차 수
 * @param phaseRemainingSeconds 현재 단계 잔여 초
 * @param phaseEndsAt 현재 단계 종료 예정 시각
 */
@Schema(description = "집중 세션 상태 변경 응답")
public record FocusSessionStatusUpdateResponse(
    @Schema(
            description = "집중 세션 ID",
            example = "session_01J9ABCDEF",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String sessionId,
    @Schema(
            description = "변경 전 상태",
            example = "FOCUSING",
            requiredMode = Schema.RequiredMode.REQUIRED)
        FocusSessionStatus previousStatus,
    @Schema(
            description = "변경 후 상태",
            example = "PAUSED",
            requiredMode = Schema.RequiredMode.REQUIRED)
        FocusSessionStatus status,
    @Schema(description = "요청 동작", example = "PAUSE", requiredMode = Schema.RequiredMode.REQUIRED)
        FocusSessionAction action,
    @Schema(
            description = "상태 변경 시각",
            example = "2026-10-13T15:10:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
        OffsetDateTime changedAt,
    @Schema(
            description = "응답 시점의 서버 시각",
            example = "2026-10-13T15:10:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
        OffsetDateTime serverTime,
    @Schema(description = "현재 회차", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
        int currentCycle,
    @Schema(description = "전체 회차", example = "3", requiredMode = Schema.RequiredMode.REQUIRED)
        int totalCycles,
    @Schema(description = "미완료 회차 수", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
        int remainingCycles,
    @Schema(
            description = "현재 단계 잔여 초",
            example = "900",
            nullable = true,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        Integer phaseRemainingSeconds,
    @Schema(
            description = "현재 단계 종료 예정 시각",
            example = "2026-10-13T15:25:00Z",
            nullable = true,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        OffsetDateTime phaseEndsAt) {

  /**
   * 업무 결과를 API 응답으로 변환한다.
   *
   * @param result 집중 세션 상태 변경 결과
   * @return API 응답
   */
  public static FocusSessionStatusUpdateResponse from(FocusSessionStatusChangeResult result) {
    return new FocusSessionStatusUpdateResponse(
        result.sessionId(),
        result.previousStatus(),
        result.status(),
        result.action(),
        result.changedAt(),
        result.serverTime(),
        result.currentCycle(),
        result.totalCycles(),
        result.remainingCycles(),
        result.phaseRemainingSeconds(),
        result.phaseEndsAt());
  }
}
