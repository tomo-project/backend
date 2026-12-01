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

/** focus_session_outbox 테이블의 Redis 동기화 작업. */
@Entity
@Table(name = "focus_session_outbox")
public class FocusSessionOutbox {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "outbox_id")
  private Long id;

  @Column(name = "session_id", nullable = false, length = 43, updatable = false)
  private String sessionId;

  @Enumerated(EnumType.STRING)
  @Column(name = "event_type", nullable = false, updatable = false)
  private FocusSessionOutboxEventType eventType;

  @Column(name = "event_version", nullable = false, updatable = false)
  private long eventVersion;

  @Column(name = "payload", nullable = false, columnDefinition = "json", updatable = false)
  private String payload;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private FocusSessionOutboxStatus status = FocusSessionOutboxStatus.PENDING;

  @Column(name = "retry_count", nullable = false)
  private int retryCount;

  @Column(name = "next_retry_at", nullable = false)
  private LocalDateTime nextRetryAt;

  @Column(name = "claim_token", length = 36)
  private String claimToken;

  @Column(name = "lease_until")
  private LocalDateTime leaseUntil;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "processed_at")
  private LocalDateTime processedAt;

  @Column(name = "last_error", columnDefinition = "text")
  private String lastError;

  protected FocusSessionOutbox() {}

  /**
   * 집중 세션 Redis 동기화 이벤트를 생성한다.
   *
   * @param sessionId 집중 세션 ID
   * @param eventType 이벤트 종류
   * @param eventVersion 세션 이벤트 버전
   * @param payload JSON 이벤트 데이터
   * @param now 생성 시각(UTC)
   */
  public FocusSessionOutbox(
      String sessionId,
      FocusSessionOutboxEventType eventType,
      long eventVersion,
      String payload,
      LocalDateTime now) {
    this.sessionId = sessionId;
    this.eventType = eventType;
    this.eventVersion = eventVersion;
    this.payload = payload;
    this.nextRetryAt = now;
    this.createdAt = now;
    this.updatedAt = now;
  }

  public Long getId() {
    return id;
  }

  public String getSessionId() {
    return sessionId;
  }

  public FocusSessionOutboxEventType getEventType() {
    return eventType;
  }

  public long getEventVersion() {
    return eventVersion;
  }

  public String getPayload() {
    return payload;
  }

  public FocusSessionOutboxStatus getStatus() {
    return status;
  }

  public int getRetryCount() {
    return retryCount;
  }

  public String getClaimToken() {
    return claimToken;
  }
}
