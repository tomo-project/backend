package com.tomo.category.service;

/** 카테고리 이름 수정 및 삭제 시 To-do에 기록된 카테고리 이름을 동기화한다. */
public interface CategoryTodoSyncPort {
  /**
   * 사용자의 기존 카테고리 이름이 기록된 To-do의 카테고리 이름을 새 이름으로 일괄 변경한다.
   *
   * @param userId 사용자 식별자
   * @param previousCategoryName 변경 전 카테고리 이름
   * @param newCategoryName 변경할 카테고리 이름
   */
  void syncUpdatedCategoryName(String userId, String previousCategoryName, String newCategoryName);

  /**
   * 사용자의 삭제된 카테고리 이름이 기록된 To-do의 카테고리 이름을 빈 문자열로 초기화한다.
   *
   * @param userId 사용자 식별자
   * @param deletedCategoryName 삭제된 카테고리 이름
   */
  void clearDeletedCategoryName(String userId, String deletedCategoryName);
}
