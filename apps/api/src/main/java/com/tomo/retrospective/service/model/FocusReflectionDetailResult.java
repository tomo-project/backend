package com.tomo.retrospective.service.model;

import com.tomo.retrospective.entity.FocusDistractionCode;
import java.util.List;

/**
 * 집중 회고 상세 조회 결과.
 *
 * @param sessionId 집중 세션 ID
 * @param focusScore 집중도 점수(1~5)
 * @param distractions 선택한 방해요소 목록
 * @param otherDistraction 기타 방해요소
 * @param note 한 줄 회고
 */
public record FocusReflectionDetailResult(
    String sessionId,
    int focusScore,
    List<FocusDistractionCode> distractions,
    String otherDistraction,
    String note) {

  /**
   * 방해요소 목록을 방어 복사해 불변으로 유지한다.
   *
   * @param sessionId 집중 세션 ID
   * @param focusScore 집중도 점수(1~5)
   * @param distractions 선택한 방해요소 목록
   * @param otherDistraction 기타 방해요소
   * @param note 한 줄 회고
   */
  public FocusReflectionDetailResult {
    distractions = distractions == null ? List.of() : List.copyOf(distractions);
  }
}
