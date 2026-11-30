package com.tomo.todo.service.model;

/** To-do 목록 정렬 기준. */
public enum TodoListSort {
  /** 예상 학습시간 오름차순. */
  ESTIMATED_MINUTES,
  /** 우선순위 높은 순(HIGH -> MEDIUM -> LOW). */
  PRIORITY
}
