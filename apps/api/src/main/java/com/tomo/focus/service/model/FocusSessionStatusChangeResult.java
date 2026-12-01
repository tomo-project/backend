package com.tomo.focus.service.model;

import com.tomo.focus.entity.FocusSessionAction;
import com.tomo.focus.entity.FocusSessionStatus;
import java.time.OffsetDateTime;

/**
 * 집중 세션 상태 변경 결과.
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
public record FocusSessionStatusChangeResult(
    String sessionId,
    FocusSessionStatus previousStatus,
    FocusSessionStatus status,
    FocusSessionAction action,
    OffsetDateTime changedAt,
    OffsetDateTime serverTime,
    int currentCycle,
    int totalCycles,
    int remainingCycles,
    Integer phaseRemainingSeconds,
    OffsetDateTime phaseEndsAt) {}
