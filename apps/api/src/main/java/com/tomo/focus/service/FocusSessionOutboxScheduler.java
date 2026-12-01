package com.tomo.focus.service;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 5초마다 집중 세션 Redis 동기화 Outbox를 전달한다. */
@Component
public class FocusSessionOutboxScheduler {
  private static final Logger LOG = LoggerFactory.getLogger(FocusSessionOutboxScheduler.class);

  private final FocusSessionOutboxClaimService claimService;
  private final FocusSessionOutboxDeliveryService deliveryService;
  private final FocusSessionOutboxRetryService retryService;

  /**
   * Outbox 선점·전달·재시도 서비스를 주입받는다.
   *
   * @param claimService 작업 선점 서비스
   * @param deliveryService Redis 전달 서비스
   * @param retryService 실패 기록 서비스
   */
  public FocusSessionOutboxScheduler(
      FocusSessionOutboxClaimService claimService,
      FocusSessionOutboxDeliveryService deliveryService,
      FocusSessionOutboxRetryService retryService) {
    this.claimService = claimService;
    this.deliveryService = deliveryService;
    this.retryService = retryService;
  }

  /** 처리 가능한 이벤트를 제한된 배치로 선점해 전달한다. */
  @Scheduled(fixedDelay = 5000)
  public void processOutbox() {
    List<FocusSessionOutboxClaimService.FocusSessionOutboxClaim> claims = claimService.claimBatch();
    for (FocusSessionOutboxClaimService.FocusSessionOutboxClaim claim : claims) {
      try {
        deliveryService.deliver(claim);
      } catch (RuntimeException exception) {
        LOG.warn("집중 세션 Outbox 전달 실패. outboxId={}", claim.outboxId(), exception);
        retryService.recordFailure(claim, exception.getClass().getSimpleName());
      }
    }
  }
}
