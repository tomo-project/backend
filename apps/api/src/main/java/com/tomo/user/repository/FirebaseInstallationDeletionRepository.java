package com.tomo.user.repository;

import com.tomo.user.entity.FirebaseInstallationDeletion;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Firebase 설치 ID 파기 Outbox 저장소. */
public interface FirebaseInstallationDeletionRepository
    extends JpaRepository<FirebaseInstallationDeletion, Long> {
  /**
   * 재시도 시각이 된 작업과 만료된 선점 작업을 조회한다.
   *
   * @param now 현재 시각(UTC)
   * @param pageable 배치 제한
   * @return 처리 후보 Outbox ID
   */
  @Query(
      value =
          "select deletion_id from firebase_installation_deletions "
              + "where (status = 'PENDING' and next_retry_at <= :now) "
              + "or (status = 'PROCESSING' and lease_until <= :now) "
              + "order by deletion_id",
      nativeQuery = true)
  List<Long> findClaimableIds(@Param("now") LocalDateTime now, Pageable pageable);

  /**
   * 대기 중인 파기 작업을 원자적으로 선점한다.
   *
   * @param id 작업 ID
   * @param claimToken 선점 토큰
   * @param leaseUntil 선점 만료 시각
   * @param now 현재 시각(UTC)
   * @return 선점한 행 수
   */
  @Modifying
  @Query(
      value =
          "update firebase_installation_deletions set status = 'PROCESSING', "
              + "claim_token = :claimToken, lease_until = :leaseUntil, updated_at = :now "
              + "where deletion_id = :id and ((status = 'PENDING' and next_retry_at <= :now) "
              + "or (status = 'PROCESSING' and lease_until <= :now))",
      nativeQuery = true)
  int claim(
      @Param("id") Long id,
      @Param("claimToken") String claimToken,
      @Param("leaseUntil") LocalDateTime leaseUntil,
      @Param("now") LocalDateTime now);

  /**
   * 작업을 배타 잠금으로 조회한다.
   *
   * @param id 작업 ID
   * @return Outbox 작업
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select d from FirebaseInstallationDeletion d where d.id = :id")
  Optional<FirebaseInstallationDeletion> findByIdForUpdate(@Param("id") Long id);

  /**
   * 선점 토큰이 일치하는 작업을 완료한다.
   *
   * @param id 작업 ID
   * @param claimToken 선점 토큰
   * @param now 완료 시각(UTC)
   * @return 갱신한 행 수
   */
  @Modifying
  @Query(
      value =
          "update firebase_installation_deletions set status = 'COMPLETED', fid = '', "
              + "processed_at = :now, updated_at = :now, claim_token = null, lease_until = null, "
              + "last_error = null where deletion_id = :id and claim_token = :claimToken",
      nativeQuery = true)
  int markCompleted(
      @Param("id") Long id,
      @Param("claimToken") String claimToken,
      @Param("now") LocalDateTime now);

  /**
   * 선점 토큰이 일치하는 실패 작업을 재시도 대기 상태로 돌린다.
   *
   * @param id 작업 ID
   * @param claimToken 선점 토큰
   * @param retryCount 증가한 재시도 수
   * @param nextRetryAt 다음 시도 시각
   * @param error 예외 종류만 기록한 오류
   * @param now 현재 시각(UTC)
   * @return 갱신한 행 수
   */
  @Modifying
  @Query(
      value =
          "update firebase_installation_deletions set status = 'PENDING', retry_count = :retryCount, "
              + "next_retry_at = :nextRetryAt, updated_at = :now, claim_token = null, "
              + "lease_until = null, last_error = :error "
              + "where deletion_id = :id and claim_token = :claimToken",
      nativeQuery = true)
  int recordFailure(
      @Param("id") Long id,
      @Param("claimToken") String claimToken,
      @Param("retryCount") int retryCount,
      @Param("nextRetryAt") LocalDateTime nextRetryAt,
      @Param("error") String error,
      @Param("now") LocalDateTime now);

  /**
   * FID가 파기 대기 또는 처리 중인지 확인한다.
   *
   * @param fid Firebase 설치 ID
   * @return 파기 작업이 미완료이면 true
   */
  @Query(
      """
      select case when count(d) > 0 then true else false end
      from FirebaseInstallationDeletion d
      where d.fid = :fid and d.status <> com.tomo.user.entity.FirebaseInstallationDeletionStatus.COMPLETED
      """)
  boolean existsUncompletedByFid(@Param("fid") String fid);
}
