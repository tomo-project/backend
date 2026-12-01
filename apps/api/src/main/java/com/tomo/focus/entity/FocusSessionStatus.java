package com.tomo.focus.entity;

/** 집중 세션 진행 상태. */
public enum FocusSessionStatus {
  /** 집중 시간이 진행 중인 상태. */
  FOCUSING,
  /** 휴식 시간이 진행 중인 상태. */
  RESTING,
  /** 집중 세션이 일시 정지된 상태. */
  PAUSED,
  /** 집중 세션 연장 여부를 기다리는 상태. */
  AWAITING_EXTENSION,
  /** 집중 세션이 정상적으로 완료된 상태. */
  COMPLETED,
  /** 집중 세션이 사용자에 의해 중단된 상태. */
  STOPPED;

  /**
   * 종료 상태 여부를 반환한다.
   *
   * @return 완료 또는 사용자 중단 상태이면 true
   */
  public boolean isTerminal() {
    return this == COMPLETED || this == STOPPED;
  }
}
