package com.tomo.todo.service.model;

import java.util.List;

/**
 * To-do 목록 조회 페이지 결과.
 *
 * @param todos 조회된 To-do 목록
 * @param page 현재 페이지 번호
 * @param size 페이지 크기
 * @param totalElements 전체 결과 수
 */
public record TodoListResult(
    List<TodoListItemResult> todos, int page, int size, long totalElements) {

  /**
   * 목록을 방어적으로 복사하여 불변 조회 결과를 생성한다.
   *
   * @param todos 조회된 To-do 목록
   * @param page 현재 페이지 번호
   * @param size 페이지 크기
   * @param totalElements 전체 결과 수
   */
  public TodoListResult {
    todos = List.copyOf(todos);
  }
}
