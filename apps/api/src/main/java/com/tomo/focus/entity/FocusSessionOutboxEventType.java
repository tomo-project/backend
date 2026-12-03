package com.tomo.focus.entity;

/** Redis에 반영할 집중 세션 Outbox 이벤트 종류. */
public enum FocusSessionOutboxEventType {
  /** Redis의 활성 집중 세션 접속 정보를 동기화한다. */
  SYNC_SESSION,

  /** Redis의 활성 집중 세션 접속 정보와 기한 목록에서 세션을 삭제한다. */
  DELETE_SESSION
}
