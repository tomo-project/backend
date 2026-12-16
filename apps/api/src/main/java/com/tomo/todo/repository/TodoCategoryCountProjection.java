package com.tomo.todo.repository;

/** 카테고리 이름별 미삭제 To-do 개수 집계 프로젝션. */
public interface TodoCategoryCountProjection {
  /**
   * 공부 카테고리 이름을 반환한다.
   *
   * @return 카테고리 이름
   */
  String getCategoryName();

  /**
   * 해당 카테고리에 속한 미삭제 To-do 개수를 반환한다.
   *
   * @return 미삭제 To-do 개수
   */
  long getTodoCount();
}
