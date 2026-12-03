package com.tomo.focus.service.model;

import java.time.OffsetDateTime;

/**
 * 활성 집중 세션 조회 결과.
 *
 * @param session 현재 사용자의 활성 집중 세션. 활성 세션이 없으면 null
 * @param serverTime 응답 시점의 서버 시각(UTC). 활성 세션이 없으면 null
 */
public record ActiveFocusSessionResult(
    ActiveFocusSessionDetails session, OffsetDateTime serverTime) {

  /**
   * 활성 집중 세션이 없는 조회 결과를 생성한다.
   *
   * @return session과 serverTime이 null인 결과
   */
  public static ActiveFocusSessionResult empty() {
    return new ActiveFocusSessionResult(null, null);
  }
}
