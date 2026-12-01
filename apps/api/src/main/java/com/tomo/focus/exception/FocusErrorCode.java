package com.tomo.focus.exception;

import com.tomo.common.exception.ErrorCode;

/** 집중 세션 API 오류 코드. */
public enum FocusErrorCode implements ErrorCode {
  /** 집중 세션을 생성할 권한이 없습니다. */
  FOCUS_SESSION_CREATE_FORBIDDEN(403, "집중 세션을 생성할 권한이 없습니다."),

  /** 다른 사용자가 등록한 To-do를 집중 세션에 연결할 수 없습니다. */
  TODO_ACCESS_FORBIDDEN(403, "다른 사용자가 등록한 To-do를 집중 세션에 연결할 수 없습니다."),

  /** 요청한 To-do가 존재하지 않습니다. */
  TODO_NOT_FOUND(404, "요청한 To-do가 존재하지 않습니다."),

  /** 이미 활성 집중 세션이 있습니다. */
  FOCUS_SESSION_ALREADY_ACTIVE(409, "이미 진행 중인 집중 세션이 있습니다.");

  private final int httpStatus;
  private final String message;

  FocusErrorCode(int httpStatus, String message) {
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
