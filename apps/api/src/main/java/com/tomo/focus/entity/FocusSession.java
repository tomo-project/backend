package com.tomo.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** focus_sessions 테이블에 대응하는 집중 세션 엔티티. */
@Entity
@Table(name = "focus_sessions")
public class FocusSession {
  @Id
  @Column(name = "session_id", nullable = false, length = 43, updatable = false)
  private String id;

  @Column(name = "users_id", nullable = false, length = 36, updatable = false)
  private String userId;

  @Column(name = "last_seen_at", nullable = false)
  private LocalDateTime lastSeenAt;

  @Column(name = "event_version", nullable = false)
  private long eventVersion;

  @Column(name = "todo_id")
  private Long todoId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private FocusSessionStatus status;

  @Column(name = "repeat_count", nullable = false)
  private int repeatCount;

  @Column(name = "focus_seconds", nullable = false)
  private int focusSeconds;

  @Column(name = "break_seconds", nullable = false)
  private int breakSeconds;

  @Column(name = "started_at", nullable = false, updatable = false)
  private LocalDateTime startedAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  protected FocusSession() {}

  /**
   * 집중 세션을 시작한다.
   *
   * @param sessionId 집중 세션 ID
   * @param userId 인증된 사용자 ID
   * @param todoId 연결할 To-do ID
   * @param repeatCount 반복 횟수
   * @param focusSeconds 회차별 집중시간(초)
   * @param breakSeconds 회차별 휴식시간(초)
   * @param startedAt 시작 시각(UTC)
   */
  public FocusSession(
      String sessionId,
      String userId,
      Long todoId,
      int repeatCount,
      int focusSeconds,
      int breakSeconds,
      LocalDateTime startedAt) {
    this.id = sessionId;
    this.userId = userId;
    this.todoId = todoId;
    this.repeatCount = repeatCount;
    this.focusSeconds = focusSeconds;
    this.breakSeconds = breakSeconds;
    this.startedAt = startedAt;
    this.updatedAt = startedAt;
    this.lastSeenAt = startedAt;
    this.eventVersion = 0;
    this.status = FocusSessionStatus.FOCUSING;
  }

  public String getId() {
    return id;
  }

  public String getUserId() {
    return userId;
  }

  public Long getTodoId() {
    return todoId;
  }

  public FocusSessionStatus getStatus() {
    return status;
  }

  public int getRepeatCount() {
    return repeatCount;
  }

  public int getFocusSeconds() {
    return focusSeconds;
  }

  public int getBreakSeconds() {
    return breakSeconds;
  }

  public LocalDateTime getStartedAt() {
    return startedAt;
  }

  public LocalDateTime getUpdatedAt() {
    return updatedAt;
  }

  public LocalDateTime getLastSeenAt() {
    return lastSeenAt;
  }

  public long getEventVersion() {
    return eventVersion;
  }
}
