package com.tomo.user.service;

import com.tomo.integration.messaging.FcmClient;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 커밋된 Firebase 설치 ID 파기 Outbox 작업을 Firebase에 전달한다. */
@Component
public class FirebaseInstallationDeletionScheduler {
  private static final Logger LOG =
      LoggerFactory.getLogger(FirebaseInstallationDeletionScheduler.class);

  private final FirebaseInstallationDeletionService deletionService;
  private final FcmClient fcmClient;

  /**
   * Outbox 서비스와 Firebase Admin 연동을 주입받는다.
   *
   * @param deletionService Firebase 파기 Outbox 서비스
   * @param fcmClient Firebase Admin 클라이언트
   */
  @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring이 관리하는 빈을 공유 의존성으로 주입받는다.")
  public FirebaseInstallationDeletionScheduler(
      FirebaseInstallationDeletionService deletionService, FcmClient fcmClient) {
    this.deletionService = deletionService;
    this.fcmClient = fcmClient;
  }

  /** 파기 작업을 처리하고 Firebase 오류는 Outbox에 재시도 시각과 함께 남긴다. */
  @Scheduled(fixedDelay = 5000)
  public void processDeletions() {
    List<FirebaseInstallationDeletionService.DeletionClaim> claims = deletionService.claimBatch();
    for (FirebaseInstallationDeletionService.DeletionClaim claim : claims) {
      process(claim);
    }
  }

  private void process(FirebaseInstallationDeletionService.DeletionClaim claim) {
    try {
      FirebaseInstallationDeletionService.DeletionTask task = deletionService.getClaimedTask(claim);
      if (task == null) {
        return;
      }
      if (!task.inUseByActiveSession()) {
        fcmClient.deleteInstallationId(task.fid());
      }
      deletionService.markCompleted(claim);
    } catch (RuntimeException exception) {
      try {
        deletionService.recordFailure(claim, exception.getClass().getSimpleName());
        LOG.warn(
            "Firebase 설치 ID 파기 실패. 다음 재시도 예약. deletionId={}, type={}",
            claim.deletionId(),
            exception.getClass().getSimpleName());
      } catch (RuntimeException retryFailure) {
        LOG.error(
            "Firebase 설치 ID 파기 실패 기록 실패. deletionId={}, type={}",
            claim.deletionId(),
            retryFailure.getClass().getSimpleName());
      }
    }
  }
}
