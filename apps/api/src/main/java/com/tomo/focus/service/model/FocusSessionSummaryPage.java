package com.tomo.focus.service.model;

import java.util.List;

/**
 * To-do 제목 결합 전의 집중 세션 목록 페이지 조회 결과.
 *
 * @param items 집중 세션 요약 목록
 * @param page 현재 페이지 번호
 * @param size 페이지 크기
 * @param totalElements 전체 결과 수
 * @param completedCount 조회 조건 내 완료(COMPLETED) 상태 세션 수
 */
public record FocusSessionSummaryPage(
    List<FocusSessionSummaryItem> items,
    int page,
    int size,
    long totalElements,
    long completedCount) {

  /**
   * 요약 목록을 방어적 복사하여 불변 모델로 생성한다.
   *
   * @param items 집중 세션 요약 목록
   * @param page 현재 페이지 번호
   * @param size 페이지 크기
   * @param totalElements 전체 결과 수
   * @param completedCount 조회 조건 내 완료(COMPLETED) 상태 세션 수
   */
  public FocusSessionSummaryPage {
    items = List.copyOf(items);
  }
}
