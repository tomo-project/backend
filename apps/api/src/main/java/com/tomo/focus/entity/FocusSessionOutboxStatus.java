package com.tomo.focus.entity;

/** 집중 세션 Outbox 작업 상태. */
public enum FocusSessionOutboxStatus {
  PENDING,
  PROCESSING,
  COMPLETED,
  FAILED
}
