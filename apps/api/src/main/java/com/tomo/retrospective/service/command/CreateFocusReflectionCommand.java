package com.tomo.retrospective.service.command;

import com.tomo.retrospective.entity.FocusDistractionCode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 집중 회고 작성 입력 값.
 *
 * @param userId 인증된 사용자 ID
 * @param sessionId 집중 세션 ID
 * @param focusScore 집중도 점수(1~5)
 * @param distractions 선택한 방해요소 목록
 * @param otherDistraction 기타 방해요소
 * @param note 한 줄 회고
 */
public record CreateFocusReflectionCommand(
    String userId,
    String sessionId,
    Integer focusScore,
    List<FocusDistractionCode> distractions,
    String otherDistraction,
    String note) {
  /**
   * 방해요소 목록을 방어 복사해 불변으로 유지한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param focusScore 집중도 점수(1~5)
   * @param distractions 선택한 방해요소 목록
   * @param otherDistraction 기타 방해요소
   * @param note 한 줄 회고
   */
  public CreateFocusReflectionCommand {
    distractions =
        distractions == null ? null : Collections.unmodifiableList(new ArrayList<>(distractions));
  }
}
