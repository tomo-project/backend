package com.tomo.focus.service.model;

import com.tomo.focus.entity.FocusSessionStatus;
import java.time.OffsetDateTime;

/**
 * 활성 집중 세션 단건 조회 결과.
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
 * @param startedAt 세션 최초 시작 시각(UTC)
 */
public record ActiveFocusSessionDetails(
    String sessionId,
    FocusSessionStatus status,
    int focusMinutes,
    int breakMinutes,
    int repeatCount,
    int currentCycle,
    int totalCycles,
    int remainingCycles,
    int phaseRemainingSeconds,
    OffsetDateTime phaseEndsAt,
    OffsetDateTime startedAt) {}
