package com.tomo.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** focus_rounds 테이블에 대응하는 집중 세션 회차 엔티티. */
@Entity
@Table(name = "focus_rounds")
public class FocusRound {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "round_id")
  private Long id;

  @Column(name = "session_id", nullable = false, length = 43, updatable = false)
  private String sessionId;

  @Column(name = "round_no", nullable = false, updatable = false)
  private int roundNo;

  @Column(name = "planned_focus_seconds", nullable = false)
  private int plannedFocusSeconds;

  @Column(name = "planned_break_seconds", nullable = false)
  private int plannedBreakSeconds;

  @Column(name = "started_at", nullable = false, updatable = false)
  private LocalDateTime startedAt;

  @Column(name = "focus_completed_at")
  private LocalDateTime focusCompletedAt;

  @Column(name = "ended_at")
  private LocalDateTime endedAt;

  protected FocusRound() {}

  /**
   * 집중 세션의 회차를 시작한다.
   *
   * @param sessionId 집중 세션 ID
   * @param roundNo 회차 번호
   * @param plannedFocusSeconds 계획된 집중시간(초)
   * @param plannedBreakSeconds 계획된 휴식시간(초)
   * @param startedAt 시작 시각(UTC)
   */
  public FocusRound(
      String sessionId,
      int roundNo,
      int plannedFocusSeconds,
      int plannedBreakSeconds,
      LocalDateTime startedAt) {
    this.sessionId = sessionId;
    this.roundNo = roundNo;
    this.plannedFocusSeconds = plannedFocusSeconds;
    this.plannedBreakSeconds = plannedBreakSeconds;
    this.startedAt = startedAt;
  }

  public Long getId() {
    return id;
  }

  public String getSessionId() {
    return sessionId;
  }

  public int getRoundNo() {
    return roundNo;
  }

  public int getPlannedFocusSeconds() {
    return plannedFocusSeconds;
  }

  public int getPlannedBreakSeconds() {
    return plannedBreakSeconds;
  }

  public LocalDateTime getStartedAt() {
    return startedAt;
  }

  public LocalDateTime getFocusCompletedAt() {
    return focusCompletedAt;
  }

  public LocalDateTime getEndedAt() {
    return endedAt;
  }
}
