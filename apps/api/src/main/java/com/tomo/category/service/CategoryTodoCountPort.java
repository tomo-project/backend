package com.tomo.category.service;

import java.util.Collection;
import java.util.Map;

/** 사용자의 공부 카테고리별 미삭제 To-do 개수를 조회한다. */
public interface CategoryTodoCountPort {
  /**
   * 사용자 소유의 삭제되지 않은 To-do를 요청한 카테고리 이름 기준으로 집계한다.
   *
   * @param userId 인증된 사용자 ID
   * @param categoryNames 개수를 조회할 카테고리 이름 목록
   * @return 요청한 카테고리 이름을 키로 하는 미삭제 To-do 개수 맵
   */
  Map<String, Long> countActiveTodosByCategoryName(String userId, Collection<String> categoryNames);
}
