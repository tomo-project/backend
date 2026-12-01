package com.tomo.focus.entity;

/** 집중 세션 진행 상태. */
public enum FocusSessionStatus {
  FOCUSING,
  RESTING,
  PAUSED,
  AWAITING_EXTENSION,
  COMPLETED,
  STOPPED
}
