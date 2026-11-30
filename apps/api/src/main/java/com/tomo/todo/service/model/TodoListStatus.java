package com.tomo.todo.service.model;

/** To-do 목록 조회 상태 조건. */
public enum TodoListStatus {
  /** 기준일(오늘) 마감 To-do. */
  TODAY,
  /** 기준일 이후 예정된 To-do. */
  EXPECTED
}
