package com.tomo.category.service.model;

/**
 * 공부 카테고리 단건 조회 결과.
 *
 * @param categoryId 카테고리 ID
 * @param name 카테고리 이름
 * @param todoCount 해당 카테고리에 속한 미삭제 To-do 개수
 */
public record CategoryItemResult(Long categoryId, String name, long todoCount) {

  /**
   * To-do 개수 결합 전의 카테고리 기본 조회 결과를 생성한다.
   *
   * @param categoryId 카테고리 ID
   * @param name 카테고리 이름
   */
  public CategoryItemResult(Long categoryId, String name) {
    this(categoryId, name, 0L);
  }
}
