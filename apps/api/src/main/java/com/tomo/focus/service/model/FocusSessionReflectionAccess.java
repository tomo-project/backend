package com.tomo.focus.service.model;

/** 집중 세션의 회고 작성 가능 여부. */
public enum FocusSessionReflectionAccess {
  /** 본인의 종료된 집중 세션으로 회고 작성이 가능한 상태. */
  AVAILABLE,

  /** 다른 사용자의 집중 세션으로 회고 작성 권한이 없는 상태. */
  FORBIDDEN
}
