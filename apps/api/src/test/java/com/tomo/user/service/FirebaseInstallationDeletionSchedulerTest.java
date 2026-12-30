package com.tomo.user.service;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomo.integration.messaging.FcmClient;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FirebaseInstallationDeletionSchedulerTest {
  private static final FirebaseInstallationDeletionService.DeletionClaim CLAIM =
      new FirebaseInstallationDeletionService.DeletionClaim(1L, "claim-token");
  private static final String FID = "c123456789012345678901";

  @Mock private FirebaseInstallationDeletionService deletionService;
  @Mock private FcmClient fcmClient;

  @Test
  @DisplayName("Firebase 삭제에 성공하면 Outbox 작업을 완료한다")
  void completesSuccessfulDeletion() {
    // given
    when(deletionService.claimBatch()).thenReturn(List.of(CLAIM));
    when(deletionService.getClaimedTask(CLAIM))
        .thenReturn(new FirebaseInstallationDeletionService.DeletionTask(FID, false));
    FirebaseInstallationDeletionScheduler scheduler =
        new FirebaseInstallationDeletionScheduler(deletionService, fcmClient);

    // when
    scheduler.processDeletions();

    // then
    verify(fcmClient).deleteInstallationId(FID);
    verify(deletionService).markCompleted(CLAIM);
  }

  @Test
  @DisplayName("활성 세션이 사용하는 FID는 Firebase에서 삭제하지 않고 작업을 완료한다")
  void preservesInstallationInUseByActiveSession() {
    // given
    when(deletionService.claimBatch()).thenReturn(List.of(CLAIM));
    when(deletionService.getClaimedTask(CLAIM))
        .thenReturn(new FirebaseInstallationDeletionService.DeletionTask(FID, true));
    FirebaseInstallationDeletionScheduler scheduler =
        new FirebaseInstallationDeletionScheduler(deletionService, fcmClient);

    // when
    scheduler.processDeletions();

    // then
    verify(fcmClient, never()).deleteInstallationId(FID);
    verify(deletionService).markCompleted(CLAIM);
  }

  @Test
  @DisplayName("Firebase 삭제 실패는 예외 메시지 없이 Outbox 재시도로 기록한다")
  void retriesFailedDeletionWithoutLoggingTheFid() {
    // given
    when(deletionService.claimBatch()).thenReturn(List.of(CLAIM));
    when(deletionService.getClaimedTask(CLAIM))
        .thenReturn(new FirebaseInstallationDeletionService.DeletionTask(FID, false));
    org.mockito.Mockito.doThrow(new IllegalStateException(FID))
        .when(fcmClient)
        .deleteInstallationId(FID);
    FirebaseInstallationDeletionScheduler scheduler =
        new FirebaseInstallationDeletionScheduler(deletionService, fcmClient);

    // when
    scheduler.processDeletions();

    // then
    verify(deletionService).recordFailure(CLAIM, "IllegalStateException");
  }
}
