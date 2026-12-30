package com.tomo.user.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.user.entity.FirebaseInstallationDeletion;
import com.tomo.user.repository.FirebaseInstallationDeletionRepository;
import com.tomo.user.repository.LoginSessionRepository;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 탈퇴 후 Firebase 설치 ID 파기 작업을 Outbox로 저장하고 재시도한다. */
@Service
public class FirebaseInstallationDeletionService {
  private static final int CLAIM_BATCH_SIZE = 1;
  private static final int LEASE_SECONDS = 30;
  private static final long MAX_RETRY_DELAY_SECONDS = 3600;

  private final FirebaseInstallationDeletionRepository deletionRepository;
  private final LoginSessionRepository loginSessionRepository;
  private final Clock clock;

  /**
   * Firebase 파기 Outbox와 로그인 세션 저장소를 주입받는다.
   *
   * @param deletionRepository Firebase 파기 Outbox 저장소
   * @param loginSessionRepository FID 사용 상태 확인 저장소
   * @param clock UTC 기준 시계
   */
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "Spring Repository와 Clock을 공유 의존성으로 주입받는다.")
  public FirebaseInstallationDeletionService(
      FirebaseInstallationDeletionRepository deletionRepository,
      LoginSessionRepository loginSessionRepository,
      Clock clock) {
    this.deletionRepository = deletionRepository;
    this.loginSessionRepository = loginSessionRepository;
    this.clock = clock;
  }

  /**
   * 탈퇴 트랜잭션에 FID 파기 작업을 함께 기록한다.
   *
   * @param userId 탈퇴 대상 사용자 ID
   * @param fids 탈퇴 대상 세션에서 확보한 FID 목록
   * @return Outbox에 등록한 파기 작업 수
   * @throws IllegalArgumentException 탈퇴 대상 사용자 ID가 비어 있는 경우
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public int enqueueForWithdrawal(String userId, List<String> fids) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("탈퇴 사용자 ID가 필요합니다.");
    }
    LocalDateTime now = now();
    List<FirebaseInstallationDeletion> deletions = new ArrayList<>();
    for (String fid :
        fids.stream().filter(value -> value != null && !value.isBlank()).distinct().toList()) {
      if (loginSessionRepository.existsActiveRegistrationForOtherUser(fid, userId, now)
          || deletionRepository.existsUncompletedByFid(fid)) {
        continue;
      }
      deletions.add(new FirebaseInstallationDeletion(fid, now));
    }
    if (!deletions.isEmpty()) {
      deletionRepository.saveAll(deletions);
    }
    return deletions.size();
  }

  /**
   * 파기가 끝나지 않은 FID인지 확인해 재등록과 외부 삭제의 경합을 방지한다.
   *
   * @param fid 확인할 Firebase 설치 ID
   * @return 파기 작업이 미완료이면 true
   */
  @Transactional(readOnly = true)
  public boolean isDeletionPending(String fid) {
    return deletionRepository.existsUncompletedByFid(fid);
  }

  /**
   * 처리 가능한 파기 작업을 제한된 lease로 원자 선점한다.
   *
   * @return 선점에 성공한 작업
   */
  @Transactional
  public List<DeletionClaim> claimBatch() {
    LocalDateTime now = now();
    List<Long> candidates =
        deletionRepository.findClaimableIds(now, PageRequest.of(0, CLAIM_BATCH_SIZE));
    List<DeletionClaim> claims = new ArrayList<>();
    for (Long id : candidates) {
      String claimToken = UUID.randomUUID().toString();
      if (deletionRepository.claim(id, claimToken, now.plusSeconds(LEASE_SECONDS), now) == 1) {
        claims.add(new DeletionClaim(id, claimToken));
      }
    }
    return List.copyOf(claims);
  }

  /**
   * 선점 소유권을 확인하고 파기할 FID와 현재 사용 여부를 조회한다.
   *
   * @param claim 선점된 작업
   * @return Firebase 파기 대상 정보. 작업을 더 이상 소유하지 않으면 null
   */
  @Transactional(readOnly = true)
  public DeletionTask getClaimedTask(DeletionClaim claim) {
    FirebaseInstallationDeletion deletion =
        deletionRepository.findById(claim.deletionId()).orElse(null);
    if (deletion == null || !claim.claimToken().equals(deletion.getClaimToken())) {
      return null;
    }
    return new DeletionTask(
        deletion.getFid(),
        loginSessionRepository.existsActiveRegistration(deletion.getFid(), now()));
  }

  /**
   * 파기 성공 또는 활성 세션 사용으로 제외된 작업을 완료한다.
   *
   * @param claim 선점된 작업
   * @throws BusinessException 완료 상태로 갱신하지 못한 경우
   */
  @Transactional
  public void markCompleted(DeletionClaim claim) {
    if (deletionRepository.markCompleted(claim.deletionId(), claim.claimToken(), now()) != 1) {
      throw new BusinessException(CommonErrorCode.CONCURRENT_REQUEST_CONFLICT);
    }
  }

  /**
   * 실패 작업을 지수형 간격으로 계속 재시도하도록 기록한다.
   *
   * @param claim 선점된 작업
   * @param errorType FID와 응답 메시지를 포함하지 않는 예외 종류
   * @throws BusinessException 재시도 상태로 갱신하지 못한 경우
   */
  @Transactional
  public void recordFailure(DeletionClaim claim, String errorType) {
    FirebaseInstallationDeletion deletion =
        deletionRepository.findByIdForUpdate(claim.deletionId()).orElse(null);
    if (deletion == null || !claim.claimToken().equals(deletion.getClaimToken())) {
      return;
    }
    int retryCount = deletion.getRetryCount() + 1;
    long delaySeconds = Math.min(1L << Math.min(retryCount - 1, 20), MAX_RETRY_DELAY_SECONDS);
    String safeError =
        errorType == null
            ? "UnknownFailure"
            : errorType.substring(0, Math.min(100, errorType.length()));
    if (deletionRepository.recordFailure(
            claim.deletionId(),
            claim.claimToken(),
            retryCount,
            now().plusSeconds(delaySeconds),
            safeError,
            now())
        != 1) {
      throw new BusinessException(CommonErrorCode.CONCURRENT_REQUEST_CONFLICT);
    }
  }

  private LocalDateTime now() {
    return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
  }

  /**
   * Outbox 작업 선점 정보.
   *
   * @param deletionId 파기 작업 ID
   * @param claimToken 작업 선점 토큰
   */
  public record DeletionClaim(Long deletionId, String claimToken) {}

  /**
   * Firebase 호출에 필요한 FID와 현재 활성 사용 여부.
   *
   * @param fid 파기 대상 Firebase 설치 ID
   * @param inUseByActiveSession 활성 세션의 사용 여부
   */
  public record DeletionTask(String fid, boolean inUseByActiveSession) {
    /** FID 원문이 로그에 노출되지 않도록 값을 마스킹한다. */
    @Override
    public String toString() {
      return "DeletionTask[fid=******, inUseByActiveSession=" + inUseByActiveSession + "]";
    }
  }
}
