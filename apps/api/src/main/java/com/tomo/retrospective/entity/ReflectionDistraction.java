package com.tomo.retrospective.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/** reflection_distractions 테이블에 대응하는 집중 회고 방해요소 엔티티. */
@Entity
@Table(name = "reflection_distractions")
@IdClass(ReflectionDistractionId.class)
public class ReflectionDistraction {
  @Id
  @Enumerated(EnumType.STRING)
  @Column(name = "distraction_code", nullable = false, updatable = false)
  private FocusDistractionCode distractionCode;

  @Id
  @Column(name = "focus_reflections_id", nullable = false, updatable = false)
  private Long focusReflectionId;

  protected ReflectionDistraction() {}

  /**
   * 집중 회고 방해요소를 생성한다.
   *
   * @param focusReflectionId 집중 회고 ID
   * @param distractionCode 방해요소 코드
   */
  public ReflectionDistraction(Long focusReflectionId, FocusDistractionCode distractionCode) {
    this.focusReflectionId = focusReflectionId;
    this.distractionCode = distractionCode;
  }

  public FocusDistractionCode getDistractionCode() {
    return distractionCode;
  }

  public Long getFocusReflectionId() {
    return focusReflectionId;
  }
}
