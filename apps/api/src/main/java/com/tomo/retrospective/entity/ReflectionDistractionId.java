package com.tomo.retrospective.entity;

import java.io.Serializable;
import java.util.Objects;

/** reflection_distractions 테이블의 복합 기본 키. */
public class ReflectionDistractionId implements Serializable {
  private static final long serialVersionUID = 1L;

  private FocusDistractionCode distractionCode;
  private Long focusReflectionId;

  protected ReflectionDistractionId() {}

  /**
   * 방해요소 복합 기본 키를 생성한다.
   *
   * @param distractionCode 방해요소 코드
   * @param focusReflectionId 집중 회고 ID
   */
  public ReflectionDistractionId(FocusDistractionCode distractionCode, Long focusReflectionId) {
    this.distractionCode = distractionCode;
    this.focusReflectionId = focusReflectionId;
  }

  public FocusDistractionCode getDistractionCode() {
    return distractionCode;
  }

  public Long getFocusReflectionId() {
    return focusReflectionId;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof ReflectionDistractionId that)) {
      return false;
    }
    return distractionCode == that.distractionCode
        && Objects.equals(focusReflectionId, that.focusReflectionId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(distractionCode, focusReflectionId);
  }
}
