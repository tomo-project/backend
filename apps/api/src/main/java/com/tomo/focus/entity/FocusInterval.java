package com.tomo.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** focus_intervals 테이블에 대응하는 집중 세션 시간 구간 엔티티. */
@Entity
@Table(name = "focus_intervals")
public class FocusInterval {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "interval_id")
  private Long id;

  @Column(name = "round_id", nullable = false, updatable = false)
  private Long roundId;

  @Enumerated(EnumType.STRING)
  @Column(name = "kind", nullable = false, updatable = false)
  private FocusIntervalKind kind;

  @Column(name = "started_at", nullable = false, updatable = false)
  private LocalDateTime startedAt;

  @Column(name = "ended_at")
  private LocalDateTime endedAt;

  protected FocusInterval() {}

  /**
   * 집중 세션의 시간 구간을 시작한다.
   *
   * @param roundId 구간이 속한 회차 ID
   * @param kind 구간 종류
   * @param startedAt 시작 시각(UTC)
   */
  public FocusInterval(Long roundId, FocusIntervalKind kind, LocalDateTime startedAt) {
    this.roundId = roundId;
    this.kind = kind;
    this.startedAt = startedAt;
  }

  public Long getId() {
    return id;
  }

  public Long getRoundId() {
    return roundId;
  }

  public FocusIntervalKind getKind() {
    return kind;
  }

  public LocalDateTime getStartedAt() {
    return startedAt;
  }

  public LocalDateTime getEndedAt() {
    return endedAt;
  }
}
