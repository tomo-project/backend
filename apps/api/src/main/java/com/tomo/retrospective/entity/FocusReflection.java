package com.tomo.retrospective.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** focus_reflections 테이블에 대응하는 집중 회고 엔티티. */
@Entity
@Table(name = "focus_reflections")
public class FocusReflection {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "focus_reflections_id")
  private Long id;

  @Column(name = "session_id", nullable = false, length = 43, updatable = false)
  private String sessionId;

  @Column(name = "focus_score", nullable = false)
  private byte focusScore;

  @Column(name = "other_distraction", length = 500)
  private String otherDistraction;

  @Column(name = "note", length = 500)
  private String note;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  protected FocusReflection() {}

  /**
   * 집중 회고를 생성한다.
   *
   * @param sessionId 집중 세션 ID
   * @param focusScore 집중도 점수(1~5)
   * @param otherDistraction 기타 방해요소
   * @param note 한 줄 회고
   * @param createdAt 생성 시각(UTC)
   */
  public FocusReflection(
      String sessionId,
      int focusScore,
      String otherDistraction,
      String note,
      LocalDateTime createdAt) {
    this.sessionId = sessionId;
    this.focusScore = (byte) focusScore;
    this.otherDistraction = otherDistraction;
    this.note = note;
    this.createdAt = createdAt;
    this.updatedAt = createdAt;
  }

  public Long getId() {
    return id;
  }

  public String getSessionId() {
    return sessionId;
  }

  public int getFocusScore() {
    return focusScore;
  }

  public String getOtherDistraction() {
    return otherDistraction;
  }

  public String getNote() {
    return note;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }
}
