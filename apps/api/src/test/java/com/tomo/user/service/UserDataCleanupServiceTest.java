package com.tomo.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.user.entity.AccountStatus;
import com.tomo.user.entity.User;
import com.tomo.user.repository.LoginSessionRepository;
import com.tomo.user.repository.SocialIdentityRepository;
import com.tomo.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class UserDataCleanupServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-30T06:00:00Z");
  private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

  @Mock private UserRepository userRepository;
  @Mock private SocialIdentityRepository socialIdentityRepository;
  @Mock private LoginSessionRepository loginSessionRepository;
  @Mock private User user;

  private UserDataCleanupService service;

  @BeforeEach
  void setUp() {
    service =
        new UserDataCleanupService(
            userRepository,
            socialIdentityRepository,
            loginSessionRepository,
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("가입 거부 시 PENDING 계정과 소셜 식별 정보를 먼저 삭제한다")
  void deletesRejectedPendingAccount() {
    // given
    when(userRepository.findByIdForUpdate("member")).thenReturn(Optional.of(user));
    when(user.getAccountStatus()).thenReturn(AccountStatus.PENDING);
    when(userRepository.deletePendingUser("member")).thenReturn(1);

    // when
    boolean deleted = service.deletePendingAccount("member");

    // then
    assertThat(deleted).isTrue();
    InOrder order = inOrder(socialIdentityRepository, userRepository);
    order.verify(socialIdentityRepository).deleteAllByUserId("member");
    order.verify(userRepository).deletePendingUser("member");
  }

  @Test
  @DisplayName("가입 완료 계정은 거부 정리 요청으로 삭제하지 않는다")
  void preservesActiveAccountOnRejectionCleanup() {
    // given
    when(userRepository.findByIdForUpdate("member")).thenReturn(Optional.of(user));
    when(user.getAccountStatus()).thenReturn(AccountStatus.ACTIVE);

    // when
    boolean deleted = service.deletePendingAccount("member");

    // then
    assertThat(deleted).isFalse();
    verify(userRepository, never()).deletePendingUser("member");
    verifyNoInteractions(socialIdentityRepository, loginSessionRepository);
  }

  @Test
  @DisplayName("최초 생성 후 24시간이 지난 PENDING 계정만 소셜 정보와 함께 삭제한다")
  void deletesExpiredPendingAccountsInOrder() {
    // given
    LocalDateTime cutoff = NOW_UTC.minusHours(24);
    when(userRepository.findExpiredPendingUsersForUpdate(cutoff, PageRequest.of(0, 100)))
        .thenReturn(List.of(user));
    when(user.getId()).thenReturn("member");
    when(socialIdentityRepository.deleteAllByUserIdIn(List.of("member"))).thenReturn(1);
    when(userRepository.deleteExpiredPendingUsers(List.of("member"), cutoff)).thenReturn(1);

    // when
    int deleted = service.deleteExpiredPendingBatch(100);

    // then
    assertThat(deleted).isEqualTo(1);
    InOrder order = inOrder(userRepository, socialIdentityRepository);
    order.verify(userRepository).findExpiredPendingUsersForUpdate(cutoff, PageRequest.of(0, 100));
    order.verify(socialIdentityRepository).deleteAllByUserIdIn(List.of("member"));
    order.verify(userRepository).deleteExpiredPendingUsers(List.of("member"), cutoff);
  }

  @Test
  @DisplayName("로그인 세션은 expires_at에 도달한 시각을 기준으로 삭제한다")
  void deletesSessionsAtExpirationTime() {
    // given
    when(loginSessionRepository.deleteExpiredBatch(NOW_UTC, 100)).thenReturn(2);

    // when
    int deleted = service.deleteExpiredLoginSessionsBatch(100);

    // then
    assertThat(deleted).isEqualTo(2);
    verify(loginSessionRepository).deleteExpiredBatch(NOW_UTC, 100);
  }

  @Test
  @DisplayName("유효하지 않은 배치 크기는 저장소에 접근하기 전에 거부한다")
  void rejectsInvalidBatchSize() {
    // when & then
    assertThatThrownBy(() -> service.deleteExpiredPendingBatch(0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> service.deleteExpiredLoginSessionsBatch(-1))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(userRepository, socialIdentityRepository, loginSessionRepository);
  }
}
