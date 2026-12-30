package com.tomo.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.user.repository.FirebaseInstallationDeletionRepository;
import com.tomo.user.repository.LoginSessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FirebaseInstallationDeletionServiceTest {
  private static final String USER_ID = "member";
  private static final String FID = "c123456789012345678901";
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 0, 0);

  @Mock private FirebaseInstallationDeletionRepository deletionRepository;
  @Mock private LoginSessionRepository loginSessionRepository;

  private FirebaseInstallationDeletionService service;

  @BeforeEach
  void setUp() {
    service =
        new FirebaseInstallationDeletionService(
            deletionRepository,
            loginSessionRepository,
            Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC));
  }

  @Test
  @DisplayName("탈퇴 FID를 등록하되 다른 활성 회원이 사용하거나 이미 대기 중인 값은 제외한다")
  void enqueuesUnusedFidsOnly() {
    // given
    String activeFid = "d123456789012345678901";
    String pendingFid = "e123456789012345678901";
    when(loginSessionRepository.existsActiveRegistrationForOtherUser(FID, USER_ID, NOW))
        .thenReturn(false);
    when(loginSessionRepository.existsActiveRegistrationForOtherUser(activeFid, USER_ID, NOW))
        .thenReturn(true);
    when(loginSessionRepository.existsActiveRegistrationForOtherUser(pendingFid, USER_ID, NOW))
        .thenReturn(false);
    when(deletionRepository.existsUncompletedByFid(FID)).thenReturn(false);
    when(deletionRepository.existsUncompletedByFid(pendingFid)).thenReturn(true);
    when(deletionRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));

    // when
    int enqueued =
        service.enqueueForWithdrawal(USER_ID, Arrays.asList(FID, FID, activeFid, pendingFid, null));

    // then
    assertThat(enqueued).isOne();
    verify(loginSessionRepository).existsActiveRegistrationForOtherUser(FID, USER_ID, NOW);
    verify(loginSessionRepository).existsActiveRegistrationForOtherUser(activeFid, USER_ID, NOW);
    verify(deletionRepository).existsUncompletedByFid(FID);
    verify(deletionRepository).existsUncompletedByFid(pendingFid);
    verify(deletionRepository).saveAll(anyList());
  }

  @Test
  @DisplayName("다른 활성 회원의 FID만 있으면 파기 작업을 만들지 않는다")
  void skipsFidInUseByAnotherActiveUser() {
    // given
    when(loginSessionRepository.existsActiveRegistrationForOtherUser(FID, USER_ID, NOW))
        .thenReturn(true);

    // when
    int enqueued = service.enqueueForWithdrawal(USER_ID, List.of(FID));

    // then
    assertThat(enqueued).isZero();
    verifyNoInteractions(deletionRepository);
  }

  @Test
  @DisplayName("파기 대기 중인 FID는 세션에 다시 등록할 수 없도록 조회한다")
  void reportsPendingDeletion() {
    // given
    when(deletionRepository.existsUncompletedByFid(FID)).thenReturn(true);

    // when
    boolean pending = service.isDeletionPending(FID);

    // then
    assertThat(pending).isTrue();
    verify(deletionRepository).existsUncompletedByFid(FID);
  }
}
