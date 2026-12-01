package com.tomo.focus.entity;

/** Redis에 반영할 집중 세션 Outbox 이벤트 종류. */
public enum FocusSessionOutboxEventType {
  SYNC_SESSION,
  DELETE_SESSION
}
