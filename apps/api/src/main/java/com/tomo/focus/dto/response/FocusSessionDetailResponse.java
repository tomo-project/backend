package com.tomo.focus.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.model.FocusSessionDetailResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/**
 * 집중 세션 상세 조회 응답 DTO.
 *
 * @param sessionId 집중 세션 ID
 * @param status 처리 후 상태
 * @param focusMinutes 설정 집중시간(분)
 * @param breakMinutes 설정 휴식시간(분)
 * @param repeatCount 반복 횟수
 * @param currentCount 집중을 완료한 회차 수
 * @param totalFocusMinutes 실제 총 집중시간(분, 연장 포함)
 * @param totalPausedMinutes 총 일시정지 시간(분)
 * @param totalBreakMinutes 실제 총 휴식시간(분)
 * @param todoId 연결된 To-do ID (미연결 시 null)
 * @param todoTitle 연결된 To-do 제목 (미연결 시 null)
 * @param recordId 작성된 집중 회고 ID (미작성 시 null)
 * @param startedAt 집중 세션 시작 시각
 * @param endedAt 세션 종료 시각
 */
@Schema(description = "집중 세션 상세 조회 응답")
@JsonInclude(JsonInclude.Include.ALWAYS)
public record FocusSessionDetailResponse(
    @Schema(
            description = "집중 세션 ID",
            example = "session_01J9ABCDEF",
            requiredMode = Schema.RequiredMode.REQUIRED)
        String sessionId,
    @Schema(
            description = "처리 후 상태",
            example = "COMPLETED",
            allowableValues = {"COMPLETED", "STOPPED"},
            requiredMode = Schema.RequiredMode.REQUIRED)
        FocusSessionStatus status,
    @Schema(description = "설정 집중시간(분)", example = "25", requiredMode = Schema.RequiredMode.REQUIRED)
        int focusMinutes,
    @Schema(description = "설정 휴식시간(분)", example = "5", requiredMode = Schema.RequiredMode.REQUIRED)
        int breakMinutes,
    @Schema(description = "반복 횟수", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
        int repeatCount,
    @Schema(
            description = "집중을 완료한 뽀모도로 회차 수",
            example = "4",
            requiredMode = Schema.RequiredMode.REQUIRED)
        int currentCount,
    @Schema(
            description = "실제 총 집중시간(분, 연장 포함)",
            example = "100",
            requiredMode = Schema.RequiredMode.REQUIRED)
        int totalFocusMinutes,
    @Schema(
            description = "총 일시정지 시간(분)",
            example = "10",
            requiredMode = Schema.RequiredMode.REQUIRED)
        int totalPausedMinutes,
    @Schema(
            description = "실제 총 휴식시간(분)",
            example = "15",
            requiredMode = Schema.RequiredMode.REQUIRED)
        int totalBreakMinutes,
    @Schema(
            description = "연결된 To-do ID (미연결 시 null)",
            example = "12",
            nullable = true,
            requiredMode = Schema.RequiredMode.REQUIRED)
        Long todoId,
    @Schema(
            description = "연결된 To-do 제목 (미연결 시 null)",
            example = "API 명세서 작성",
            nullable = true,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String todoTitle,
    @Schema(
            description = "작성된 집중 회고 ID (미작성 시 null)",
            example = "1",
            nullable = true,
            requiredMode = Schema.RequiredMode.REQUIRED)
        Long recordId,
    @Schema(
            description = "집중 세션 시작 시각",
            example = "2026-10-06T01:00:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
        OffsetDateTime startedAt,
    @Schema(
            description = "세션 종료 시각",
            example = "2026-10-06T03:05:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
        OffsetDateTime endedAt) {

  /**
   * 서비스 조회 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 집중 세션 상세 조회 결과
   * @return 집중 세션 상세 조회 응답
   */
  public static FocusSessionDetailResponse from(FocusSessionDetailResult result) {
    return new FocusSessionDetailResponse(
        result.sessionId(),
        result.status(),
        result.focusMinutes(),
        result.breakMinutes(),
        result.repeatCount(),
        result.currentCount(),
        result.totalFocusMinutes(),
        result.totalPausedMinutes(),
        result.totalBreakMinutes(),
        result.todoId(),
        result.todoTitle(),
        result.recordId(),
        result.startedAt(),
        result.endedAt());
  }
}
