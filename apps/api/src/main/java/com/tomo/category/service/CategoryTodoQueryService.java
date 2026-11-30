package com.tomo.category.service;

/** To-do 기능에서 공부 카테고리 존재 여부를 조회하는 공개 인터페이스. */
public interface CategoryTodoQueryService {

  /**
   * 해당 사용자에게 지정한 이름의 공부 카테고리가 존재하는지 확인한다.
   *
   * @param userId 사용자 ID
   * @param categoryName 카테고리 이름
   * @return 카테고리가 존재하면 true
   */
  boolean existsUserCategory(String userId, String categoryName);
}
