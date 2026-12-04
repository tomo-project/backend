package com.tomo.focus.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.repository.FocusIntervalRepository;
import com.tomo.focus.repository.FocusRoundRepository;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.model.FocusSessionReflectionAccess;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class FocusReflectionSessionQueryTest {
  private static final String USER_ID = "user-id";
  private static final String OTHER_USER_ID = "other-user-id";
  private static final String SESSION_ID = "session_01J9ABCDEF";
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-10-13T15:30:00Z"), ZoneOffset.UTC);

  @Mock private FocusSessionRepository focusSessionRepository;
  @Mock private FocusRoundRepository focusRoundRepository;
  @Mock private FocusIntervalRepository focusIntervalRepository;

  private FocusQueryService service;

  @BeforeEach
  void setUp() {
    service =
        new FocusQueryService(
            focusSessionRepository, focusRoundRepository, focusIntervalRepository, FIXED_CLOCK);
  }

  @ParameterizedTest
  @EnumSource(
      value = FocusSessionStatus.class,
      names = {"COMPLETED", "STOPPED"})
  @DisplayName("본인 소유의 종료된 집중 세션은 AVAILABLE을 반환한다")
  void returnsAvailableForOwnedTerminalSession(FocusSessionStatus status) {
    // given
    FocusSession session = createSession(USER_ID, status);
    when(focusSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(session));

    // when
    FocusSessionReflectionAccess access = service.getSessionForReflection(USER_ID, SESSION_ID);

    // then
    assertThat(access).isEqualTo(FocusSessionReflectionAccess.AVAILABLE);
  }

  @Test
  @DisplayName("다른 사용자 소유의 집중 세션은 종료 여부와 무관하게 FORBIDDEN을 반환한다")
  void returnsForbiddenForOtherUsersSession() {
    // given
    FocusSession session = createSession(OTHER_USER_ID, FocusSessionStatus.FOCUSING);
    when(focusSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(session));

    // when
    FocusSessionReflectionAccess access = service.getSessionForReflection(USER_ID, SESSION_ID);

    // then
    assertThat(access).isEqualTo(FocusSessionReflectionAccess.FORBIDDEN);
  }

  @ParameterizedTest
  @EnumSource(
      value = FocusSessionStatus.class,
      names = {"FOCUSING", "PAUSED", "RESTING", "AWAITING_EXTENSION"})
  @DisplayName("종료되지 않은 본인 집중 세션이면 FOCUS_SESSION_NOT_COMPLETED 예외를 던진다")
  void throwsNotCompletedForNonTerminalSession(FocusSessionStatus status) {
    // given
    FocusSession session = createSession(USER_ID, status);
    when(focusSessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(session));

    // when
    Throwable thrown = catchThrowable(() -> service.getSessionForReflection(USER_ID, SESSION_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_NOT_COMPLETED));
  }

  @Test
  @DisplayName("존재하지 않는 집중 세션이면 FOCUS_SESSION_NOT_FOUND 예외를 던진다")
  void throwsNotFoundWhenSessionDoesNotExist() {
    // given
    when(focusSessionRepository.findById(SESSION_ID)).thenReturn(Optional.empty());

    // when
    Throwable thrown = catchThrowable(() -> service.getSessionForReflection(USER_ID, SESSION_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_NOT_FOUND));
  }

  @Test
  @DisplayName("userId가 비어 있으면 INVALID_ACCESS_TOKEN 예외를 던진다")
  void rejectsBlankUserId() {
    // given
    String blankUserId = " ";

    // when
    Throwable thrown =
        catchThrowable(() -> service.getSessionForReflection(blankUserId, SESSION_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));
    verifyNoInteractions(focusSessionRepository);
  }

  @Test
  @DisplayName("sessionId가 비어 있으면 INVALID_REQUEST 예외를 던진다")
  void rejectsBlankSessionId() {
    // given
    String blankSessionId = " ";

    // when
    Throwable thrown =
        catchThrowable(() -> service.getSessionForReflection(USER_ID, blankSessionId));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusSessionRepository);
  }

  @Test
  @DisplayName("집중 세션 소유자 확인 시 본인 소유이면 true, 타인 소유이거나 세션이 없으면 false를 반환한다")
  void checksSessionOwnership() {
    // given
    FocusSession ownedSession = createSession(USER_ID, FocusSessionStatus.COMPLETED);
    FocusSession otherUsersSession = createSession(OTHER_USER_ID, FocusSessionStatus.COMPLETED);
    when(focusSessionRepository.findById(SESSION_ID))
        .thenReturn(Optional.of(ownedSession))
        .thenReturn(Optional.of(otherUsersSession))
        .thenReturn(Optional.empty());

    // when
    boolean ownedResult = service.isSessionOwner(USER_ID, SESSION_ID);
    boolean otherResult = service.isSessionOwner(USER_ID, SESSION_ID);
    boolean missingResult = service.isSessionOwner(USER_ID, SESSION_ID);

    // then
    assertThat(ownedResult).isTrue();
    assertThat(otherResult).isFalse();
    assertThat(missingResult).isFalse();
  }

  @Test
  @DisplayName("소유자 확인 시 userId 또는 sessionId가 비어 있으면 예외를 던진다")
  void rejectsInvalidInputsWhenCheckingSessionOwnership() {
    // given
    String blankUserId = " ";
    String blankSessionId = "";

    // when
    Throwable userThrown = catchThrowable(() -> service.isSessionOwner(blankUserId, SESSION_ID));
    Throwable sessionThrown = catchThrowable(() -> service.isSessionOwner(USER_ID, blankSessionId));

    // then
    assertThat(userThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));
    assertThat(sessionThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusSessionRepository);
  }

  private FocusSession createSession(String ownerId, FocusSessionStatus status) {
    LocalDateTime startedAt = LocalDateTime.of(2026, 10, 6, 1, 0, 0);
    FocusSession session = new FocusSession(SESSION_ID, ownerId, null, 4, 1500, 300, startedAt);
    ReflectionTestUtils.setField(session, "status", status);
    return session;
  }
}
