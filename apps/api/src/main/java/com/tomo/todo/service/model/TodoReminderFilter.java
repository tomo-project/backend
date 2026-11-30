package com.tomo.todo.service.model;

/** To-do 목록 알림 설정 여부 필터. */
public enum TodoReminderFilter {
  /** 알림이 설정된 To-do만 조회. */
  REMINDER,
  /** 알림이 설정되지 않은 To-do만 조회. */
  NO_REMINDER
}
