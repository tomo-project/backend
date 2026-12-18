package com.tomo.focus.service.model;

import com.tomo.focus.entity.FocusSessionStatus;
import java.time.OffsetDateTime;

/**
 * 집중 세션 상세 조회 결과.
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
 * @param todoId 연결된 To-do ID (없으면 null)
 * @param todoTitle 연결된 To-do 제목 (없으면 null)
 * @param recordId 작성된 집중 회고 ID (없으면 null)
 * @param startedAt 집중 세션 시작 시각(UTC)
 * @param endedAt 세션 종료 시각(UTC)
 */
public record FocusSessionDetailResult(
    String sessionId,
    FocusSessionStatus status,
    int focusMinutes,
    int breakMinutes,
    int repeatCount,
    int currentCount,
    int totalFocusMinutes,
    int totalPausedMinutes,
    int totalBreakMinutes,
    Long todoId,
    String todoTitle,
    Long recordId,
    OffsetDateTime startedAt,
    OffsetDateTime endedAt) {}
