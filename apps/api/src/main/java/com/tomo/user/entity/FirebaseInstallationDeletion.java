package com.tomo.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** 탈퇴 후 Firebase 설치 ID 파기를 재시도하기 위한 Outbox 작업. */
@Entity
@Table(name = "firebase_installation_deletions")
public class FirebaseInstallationDeletion {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "deletion_id")
  private Long id;

  @Column(name = "fid", nullable = false, length = 128, updatable = false)
  private String fid;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private FirebaseInstallationDeletionStatus status = FirebaseInstallationDeletionStatus.PENDING;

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

  @Column(name = "last_error", length = 100)
  private String lastError;

  protected FirebaseInstallationDeletion() {}

  /**
   * Firebase 설치 ID 파기 작업을 생성한다.
   *
   * @param fid Firebase 설치 ID
   * @param now 생성 시각(UTC)
   */
  public FirebaseInstallationDeletion(String fid, LocalDateTime now) {
    this.fid = fid;
    this.nextRetryAt = now;
    this.createdAt = now;
    this.updatedAt = now;
  }

  public Long getId() {
    return id;
  }

  public String getFid() {
    return fid;
  }

  public FirebaseInstallationDeletionStatus getStatus() {
    return status;
  }

  public int getRetryCount() {
    return retryCount;
  }

  public String getClaimToken() {
    return claimToken;
  }

  /** 로그 등에 FID가 노출되지 않도록 값을 마스킹한다. */
  @Override
  public String toString() {
    return "FirebaseInstallationDeletion[id=" + id + ", fid=******, status=" + status + "]";
  }
}
