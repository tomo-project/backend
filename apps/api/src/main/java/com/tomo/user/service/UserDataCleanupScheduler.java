package com.tomo.user.service;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 가입 미완료 계정과 만료된 로그인 세션을 주기적으로 정리한다. */
@Component
public class UserDataCleanupScheduler {
  private static final Logger LOG = LoggerFactory.getLogger(UserDataCleanupScheduler.class);
  private static final int BATCH_SIZE = 100;
  private static final int MAX_BATCHES_PER_RUN = 10;

  private final UserDataCleanupService cleanupService;

  /**
   * 사용자 데이터 정리 서비스를 주입받는다.
   *
   * @param cleanupService 사용자 데이터 정리 서비스
   */
  @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Spring이 관리하는 빈을 공유 의존성으로 주입받는다.")
  public UserDataCleanupScheduler(UserDataCleanupService cleanupService) {
    this.cleanupService = cleanupService;
  }

  /** 서버 시작 후 실행하고 이후 매분 만료 데이터를 제한된 배치로 정리한다. */
  @Scheduled(fixedDelay = 60_000L)
  public void cleanExpiredUserData() {
    cleanPendingAccounts();
    cleanExpiredLoginSessions();
  }

  private void cleanPendingAccounts() {
    for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
      try {
        if (cleanupService.deleteExpiredPendingBatch(BATCH_SIZE) < BATCH_SIZE) {
          return;
        }
      } catch (RuntimeException exception) {
        LOG.error("가입 미완료 계정 정리 실패. 다음 실행에서 재시도", exception);
        return;
      }
    }
  }

  private void cleanExpiredLoginSessions() {
    for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
      try {
        if (cleanupService.deleteExpiredLoginSessionsBatch(BATCH_SIZE) < BATCH_SIZE) {
          return;
        }
      } catch (RuntimeException exception) {
        LOG.error("만료 로그인 세션 정리 실패. 다음 실행에서 재시도", exception);
        return;
      }
    }
  }
}
