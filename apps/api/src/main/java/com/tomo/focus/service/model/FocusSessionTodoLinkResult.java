package com.tomo.focus.service.model;

import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 집중 세션 To-do 연결 결과.
 *
 * @param sessionId 집중 세션 ID
 * @param status 처리 후 상태
 * @param focusMinutes 설정 집중시간(분)
 * @param breakMinutes 설정 휴식시간(분)
 * @param repeatCount 반복 횟수
 * @param startedAt 시작 시각(UTC)
 */
public record FocusSessionTodoLinkResult(
    String sessionId,
    FocusSessionStatus status,
    int focusMinutes,
    int breakMinutes,
    int repeatCount,
    OffsetDateTime startedAt) {

  /**
   * 집중 세션 엔티티를 To-do 연결 결과로 변환한다.
   *
   * @param session 집중 세션 엔티티
   * @return 집중 세션 To-do 연결 결과
   */
  public static FocusSessionTodoLinkResult from(FocusSession session) {
    return new FocusSessionTodoLinkResult(
        session.getId(),
        session.getStatus(),
        session.getFocusSeconds() / 60,
        session.getBreakSeconds() / 60,
        session.getRepeatCount(),
        session.getStartedAt().atOffset(ZoneOffset.UTC));
  }
}
