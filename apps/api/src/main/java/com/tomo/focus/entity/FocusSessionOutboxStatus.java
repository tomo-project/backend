package com.tomo.focus.entity;

/** 집중 세션 Outbox 작업 상태. */
public enum FocusSessionOutboxStatus {
  /** 아직 처리되지 않았거나 재시도를 대기 중인 상태. */
  PENDING,
  /** 워커가 선점하여 Redis 동기화를 처리 중인 상태. */
  PROCESSING,
  /** Redis 동기화 처리가 정상 완료된 상태. */
  COMPLETED,
  /** 최대 재시도 횟수를 초과하여 실패로 보류된 상태. */
  FAILED
}
