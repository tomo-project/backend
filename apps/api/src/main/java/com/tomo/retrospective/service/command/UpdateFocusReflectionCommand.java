package com.tomo.retrospective.service.command;

import com.tomo.retrospective.entity.FocusDistractionCode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * 집중 회고 수정 입력 값.
 *
 * @param userId 인증된 사용자 ID
 * @param recordId 수정할 집중 회고 ID
 * @param focusScore 변경할 집중도 점수(1~5)
 * @param distractions 변경할 방해요소 목록
 * @param otherDistraction 변경할 기타 방해요소
 * @param note 변경할 한 줄 회고
 * @param providedFields 요청에 명시된 수정 대상 필드 집합
 */
public record UpdateFocusReflectionCommand(
    String userId,
    Long recordId,
    Integer focusScore,
    List<FocusDistractionCode> distractions,
    String otherDistraction,
    String note,
    Set<Field> providedFields) {

  /** 집중 회고 부분 수정 시 요청 본문에 명시할 수 있는 필드 식별자. */
  public enum Field {
    /** 집중도 점수. */
    FOCUS_SCORE,

    /** 방해요소 목록. */
    DISTRACTIONS,

    /** 기타 방해요소. */
    OTHER_DISTRACTION,

    /** 한 줄 회고. */
    NOTE
  }

  /**
   * 방해요소 목록과 명시된 필드 집합을 방어 복사해 불변으로 유지한다.
   *
   * @param userId 인증된 사용자 ID
   * @param recordId 수정할 집중 회고 ID
   * @param focusScore 변경할 집중도 점수(1~5)
   * @param distractions 변경할 방해요소 목록
   * @param otherDistraction 변경할 기타 방해요소
   * @param note 변경할 한 줄 회고
   * @param providedFields 요청에 명시된 수정 대상 필드 집합
   */
  public UpdateFocusReflectionCommand {
    distractions =
        distractions == null ? null : Collections.unmodifiableList(new ArrayList<>(distractions));
    providedFields = providedFields == null ? Set.of() : Set.copyOf(providedFields);
  }
}
