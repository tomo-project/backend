package com.tomo.focus.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.model.ActiveFocusSessionDetails;
import com.tomo.focus.service.model.ActiveFocusSessionResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/**
 * 활성 집중 세션 조회 응답 DTO.
 *
 * @param session 현재 사용자의 활성 집중 세션. 없으면 null
 * @param serverTime 응답 시점의 서버 시각. 활성 세션이 없으면 생략
 */
@Schema(description = "활성 집중 세션 조회 응답")
public record FocusSessionActiveResponse(
    @Schema(
            description = "현재 사용자의 활성 집중 세션 (활성 세션이 없으면 null)",
            nullable = true,
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.ALWAYS)
        ActiveSessionResponse session,
    @Schema(
            description = "응답 시점의 서버 시각",
            example = "2026-10-13T10:10:00Z",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        OffsetDateTime serverTime) {

  /**
   * 서비스 조회 결과를 HTTP 응답으로 변환한다.
   *
   * @param result 활성 집중 세션 조회 결과
   * @return 활성 집중 세션 조회 응답
   */
  public static FocusSessionActiveResponse from(ActiveFocusSessionResult result) {
    if (result.session() == null) {
      return new FocusSessionActiveResponse(null, null);
    }
    return new FocusSessionActiveResponse(
        ActiveSessionResponse.from(result.session()), result.serverTime());
  }

  /**
   * 활성 집중 세션 상세 응답 객체.
   *
   * @param sessionId 집중 세션 ID
   * @param status 서버 기준 현재 상태
   * @param focusMinutes 설정한 집중 시간(분)
   * @param breakMinutes 설정한 휴식 시간(분)
   * @param repeatCount 세션 생성 시 설정한 반복 횟수
   * @param currentCycle 현재 진행 중인 회차
   * @param totalCycles 전체 회차
   * @param remainingCycles 현재 회차를 포함한 미완료 회차 수
   * @param phaseRemainingSeconds 현재 집중 또는 휴식 단계의 서버 기준 잔여 초
   * @param phaseEndsAt 현재 단계 종료 예정 시각
   * @param startedAt 세션 최초 시작 시각
   * @param todoId 연결된 To-do ID (미연결 시 null)
   * @param todoTitle 연결된 To-do 제목 (미연결 시 null)
   * @param categoryName 연결된 To-do의 공부 카테고리 이름 (미연결·카테고리 미지정 시 null)
   */
  @Schema(description = "활성 집중 세션 객체")
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record ActiveSessionResponse(
      @Schema(
              description = "집중 세션 ID",
              example = "session_01J9ABCDEF",
              requiredMode = Schema.RequiredMode.REQUIRED)
          String sessionId,
      @Schema(
              description = "서버 기준 현재 상태",
              example = "FOCUSING",
              allowableValues = {"FOCUSING", "PAUSED", "RESTING", "AWAITING_EXTENSION"},
              requiredMode = Schema.RequiredMode.REQUIRED)
          FocusSessionStatus status,
      @Schema(
              description = "설정한 집중 시간(분)",
              example = "25",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int focusMinutes,
      @Schema(
              description = "설정한 휴식 시간(분)",
              example = "5",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int breakMinutes,
      @Schema(
              description = "세션 생성 시 설정한 반복 횟수",
              example = "4",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int repeatCount,
      @Schema(
              description = "현재 진행 중인 회차",
              example = "1",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int currentCycle,
      @Schema(description = "전체 회차", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
          int totalCycles,
      @Schema(
              description = "현재 회차를 포함한 미완료 회차 수",
              example = "4",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int remainingCycles,
      @Schema(
              description = "현재 집중 또는 휴식 단계의 서버 기준 잔여 초",
              example = "900",
              requiredMode = Schema.RequiredMode.REQUIRED)
          int phaseRemainingSeconds,
      @Schema(
              description = "현재 단계 종료 예정 시각 (PAUSED 또는 AWAITING_EXTENSION에서는 null)",
              example = "2026-10-13T10:25:00Z",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          OffsetDateTime phaseEndsAt,
      @Schema(
              description = "세션 최초 시작 시각",
              example = "2026-10-13T10:00:00Z",
              requiredMode = Schema.RequiredMode.REQUIRED)
          OffsetDateTime startedAt,
      @Schema(
              description = "연결된 To-do ID (미연결 시 null)",
              example = "12",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          Long todoId,
      @Schema(
              description = "연결된 To-do 제목 (미연결 시 null)",
              example = "API 명세서 작성",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          String todoTitle,
      @Schema(
              description = "연결된 To-do의 공부 카테고리 이름 (미연결 또는 카테고리 미지정 시 null)",
              example = "백엔드",
              nullable = true,
              requiredMode = Schema.RequiredMode.NOT_REQUIRED)
          String categoryName) {

    /**
     * 활성 세션 상세 결과를 응답 객체로 변환한다.
     *
     * @param details 활성 세션 상세 결과
     * @return 활성 세션 응답 객체
     */
    public static ActiveSessionResponse from(ActiveFocusSessionDetails details) {
      return new ActiveSessionResponse(
          details.sessionId(),
          details.status(),
          details.focusMinutes(),
          details.breakMinutes(),
          details.repeatCount(),
          details.currentCycle(),
          details.totalCycles(),
          details.remainingCycles(),
          details.phaseRemainingSeconds(),
          details.phaseEndsAt(),
          details.startedAt(),
          details.todoId(),
          details.todoTitle(),
          details.categoryName());
    }
  }
}
