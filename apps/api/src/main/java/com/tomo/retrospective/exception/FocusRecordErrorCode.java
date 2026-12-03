package com.tomo.retrospective.exception;

import com.tomo.common.exception.ErrorCode;

/** 집중 회고(기록) API 오류 코드. */
public enum FocusRecordErrorCode implements ErrorCode {
  /** recordId가 올바르지 않거나 유효한 ID 형식이 아닙니다. */
  INVALID_RECORD_ID(400, "recordId가 올바르지 않거나 유효한 ID 형식이 아닙니다."),

  /** 다른 사용자의 집중 세션에 회고를 작성할 권한이 없습니다. */
  FOCUS_RECORD_CREATE_FORBIDDEN(403, "다른 사용자의 집중 세션에 회고를 작성할 권한이 없습니다."),

  /** 다른 사용자가 작성한 집중 회고를 수정할 권한이 없습니다. */
  FOCUS_RECORD_UPDATE_FORBIDDEN(403, "다른 사용자가 작성한 집중 회고를 수정할 권한이 없습니다."),

  /** 다른 사용자가 작성한 집중 회고를 조회할 권한이 없습니다. */
  FOCUS_RECORD_VIEW_FORBIDDEN(403, "다른 사용자가 작성한 집중 회고를 조회할 권한이 없습니다."),

  /** 요청한 집중 회고가 존재하지 않습니다. */
  FOCUS_RECORD_NOT_FOUND(404, "요청한 집중 회고가 존재하지 않습니다."),

  /** 해당 집중 세션에 이미 작성된 회고가 존재합니다. */
  FOCUS_RECORD_ALREADY_EXISTS(409, "해당 집중 세션에 이미 작성된 회고가 존재합니다."),

  /** 동일한 집중 회고에 대한 동시 수정 요청으로 충돌이 발생했습니다. */
  FOCUS_RECORD_UPDATE_CONFLICT(409, "동일한 집중 회고에 대한 동시 수정 요청으로 충돌이 발생했습니다.");

  private final int httpStatus;
  private final String message;

  FocusRecordErrorCode(int httpStatus, String message) {
    this.httpStatus = httpStatus;
    this.message = message;
  }

  @Override
  public String code() {
    return name();
  }

  @Override
  public String message() {
    return message;
  }

  @Override
  public int httpStatus() {
    return httpStatus;
  }
}
