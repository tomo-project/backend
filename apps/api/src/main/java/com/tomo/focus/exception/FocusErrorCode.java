package com.tomo.focus.exception;

import com.tomo.common.exception.ErrorCode;

/** 집중 세션 API 오류 코드. */
public enum FocusErrorCode implements ErrorCode {
  /** sessionId가 올바르지 않거나 유효한 ID 형식이 아닙니다. */
  INVALID_SESSION_ID(400, "sessionId가 올바르지 않거나 유효한 ID 형식이 아닙니다."),

  /** 집중 세션을 생성할 권한이 없습니다. */
  FOCUS_SESSION_CREATE_FORBIDDEN(403, "집중 세션을 생성할 권한이 없습니다."),

  /** 본인의 집중 세션이 아니거나 연결할 To-do에 접근할 권한이 없습니다. */
  FOCUS_SESSION_TODO_LINK_FORBIDDEN(403, "본인의 집중 세션이 아니거나 다른 사용자의 To-do를 연결할 권한이 없습니다."),

  /** 다른 사용자가 등록한 To-do를 집중 세션에 연결할 수 없습니다. */
  TODO_ACCESS_FORBIDDEN(403, "다른 사용자가 등록한 To-do를 집중 세션에 연결할 수 없습니다."),

  /** 다른 사용자의 집중 세션 상태를 변경할 수 없습니다. */
  FOCUS_SESSION_STATUS_UPDATE_FORBIDDEN(403, "다른 사용자의 집중 세션 상태를 변경할 수 없습니다."),

  /** 활성 집중 세션을 조회할 권한이 없습니다. */
  FOCUS_SESSION_VIEW_FORBIDDEN(403, "활성 집중 세션을 조회할 권한이 없습니다."),

  /** 다른 사용자의 집중 세션 시간을 연장할 수 없습니다. */
  FOCUS_SESSION_EXTEND_FORBIDDEN(403, "다른 사용자의 집중 세션 시간을 연장할 수 없습니다."),

  /** 다른 사용자의 집중 세션 결과를 조회할 수 없습니다. */
  FOCUS_SESSION_RECORD_VIEW_FORBIDDEN(403, "다른 사용자의 집중 세션 결과를 조회할 수 없습니다."),

  /** 요청한 To-do가 존재하지 않습니다. */
  TODO_NOT_FOUND(404, "요청한 To-do가 존재하지 않습니다."),

  /** 요청한 집중 세션이 존재하지 않습니다. */
  FOCUS_SESSION_NOT_FOUND(404, "요청한 집중 세션이 존재하지 않습니다."),

  /** 이미 활성 집중 세션이 있습니다. */
  FOCUS_SESSION_ALREADY_ACTIVE(409, "이미 진행 중인 집중 세션이 있어 새로운 집중 세션을 시작할 수 없습니다."),

  /** 종료된 집중 세션에는 To-do를 연결할 수 없습니다. */
  FOCUS_SESSION_TODO_LINK_CONFLICT(409, "종료된 집중 세션에는 To-do를 연결할 수 없습니다."),

  /** 현재 집중 세션 상태에서 요청한 동작을 수행할 수 없습니다. */
  INVALID_FOCUS_SESSION_STATE(409, "현재 집중 세션 상태에서 요청한 동작을 수행할 수 없습니다."),

  /** 현재 집중 세션 상태에서는 시간을 연장할 수 없습니다. */
  FOCUS_SESSION_EXTENSION_CONFLICT(409, "현재 집중 세션 상태에서는 시간을 연장할 수 없습니다."),

  /** 집중 세션이 종료되지 않아 결과를 조회할 수 없습니다. */
  FOCUS_SESSION_RECORD_NOT_READY(409, "집중 세션이 종료되지 않아 결과를 조회할 수 없습니다."),

  /** 집중 세션이 종료되지 않아 회고를 작성할 수 없습니다. */
  FOCUS_SESSION_NOT_COMPLETED(409, "집중 세션이 종료되지 않아 회고를 작성할 수 없습니다.");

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
