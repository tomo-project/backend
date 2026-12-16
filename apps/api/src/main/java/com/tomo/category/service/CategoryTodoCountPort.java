package com.tomo.category.service;

import java.util.Map;

/** 사용자의 공부 카테고리별 미삭제 To-do 개수를 조회한다. */
public interface CategoryTodoCountPort {
  /**
   * 사용자 소유의 삭제되지 않은 To-do를 카테고리 이름별로 집계한다.
   *
   * @param userId 인증된 사용자 ID
   * @return 카테고리 이름별 미삭제 To-do 개수 맵
   */
  Map<String, Long> countActiveTodosByCategoryName(String userId);
}
