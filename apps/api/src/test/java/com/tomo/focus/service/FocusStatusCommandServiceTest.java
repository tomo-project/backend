package com.tomo.focus.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.entity.FocusInterval;
import com.tomo.focus.entity.FocusIntervalKind;
import com.tomo.focus.entity.FocusRound;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionAction;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.repository.FocusIntervalRepository;
import com.tomo.focus.repository.FocusRoundRepository;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.command.ChangeFocusSessionStatusCommand;
import com.tomo.focus.service.command.ExtendFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionStatusChangeOutcome;
import com.tomo.user.repository.UserRepository;
import com.tomo.user.service.UserFocusSessionLockService;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FocusStatusCommandServiceTest {
  private static final String USER_ID = "user-id";
  private static final String SESSION_ID = "session_01J9ABCDEF";
  private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 10, 6, 1, 0);

  @Mock private FocusSessionRepository focusSessionRepository;
  @Mock private FocusRoundRepository focusRoundRepository;
  @Mock private FocusIntervalRepository focusIntervalRepository;
  @Mock private FocusSessionOutboxPublisher outboxPublisher;
  @Mock private UserFocusSessionLockService userFocusSessionLockService;
  @Mock private UserRepository userRepository;

  private FocusStatusCommandService service;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-10-06T01:00:10Z"), ZoneOffset.UTC);
    service =
        new FocusStatusCommandService(
            focusSessionRepository,
            focusRoundRepository,
            focusIntervalRepository,
            outboxPublisher,
            userFocusSessionLockService,
            userRepository,
            clock);
  }

  @Test
  @DisplayName("집중 중 PAUSE는 열린 FOCUS를 닫고 남은 시간과 접속 Outbox를 기록한다")
  void pausesFocusAndPublishesOutbox() {
    FocusSession focusingSession = session(FocusSessionStatus.FOCUSING, STARTED_AT, 0);
    FocusSession pausedSession = session(FocusSessionStatus.PAUSED, STARTED_AT, 0);
    FocusSession contactedSession =
        session(FocusSessionStatus.PAUSED, STARTED_AT.plusSeconds(10), 1);
    FocusRound round = round(1, 1500, 300, null, null);
    FocusInterval openFocus = interval(FocusIntervalKind.FOCUS, STARTED_AT, null);
    FocusInterval closedFocus =
        interval(FocusIntervalKind.FOCUS, STARTED_AT, STARTED_AT.plusSeconds(10));
    prepare(focusingSession, round, openFocus);
    when(focusSessionRepository.updateStatus(
            SESSION_ID, FocusSessionStatus.PAUSED, STARTED_AT.plusSeconds(10)))
        .thenReturn(1);
    when(focusSessionRepository.recordSuccessfulContact(SESSION_ID, STARTED_AT.plusSeconds(10)))
        .thenReturn(1);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(
            Optional.of(focusingSession),
            Optional.of(pausedSession),
            Optional.of(contactedSession));
    when(focusIntervalRepository.closeOpenInterval(1L, STARTED_AT.plusSeconds(10))).thenReturn(1);
    when(focusIntervalRepository.findById(1L)).thenReturn(Optional.of(closedFocus));
    when(focusIntervalRepository.saveAndFlush(any(FocusInterval.class)))
        .thenAnswer(invocation -> invocation.<FocusInterval>getArgument(0));

    FocusSessionStatusChangeOutcome outcome =
        service.changeStatus(
            new ChangeFocusSessionStatusCommand(USER_ID, SESSION_ID, FocusSessionAction.PAUSE));

    assertThat(outcome.recoveryExpired()).isFalse();
    assertThat(outcome.result().previousStatus()).isEqualTo(FocusSessionStatus.FOCUSING);
    assertThat(outcome.result().status()).isEqualTo(FocusSessionStatus.PAUSED);
    assertThat(outcome.result().phaseRemainingSeconds()).isEqualTo(1490);
    assertThat(outcome.result().phaseEndsAt()).isNull();
    verify(focusIntervalRepository).closeOpenInterval(1L, STARTED_AT.plusSeconds(10));
    verify(focusSessionRepository).recordSuccessfulContact(SESSION_ID, STARTED_AT.plusSeconds(10));
    verify(outboxPublisher).publish(contactedSession, STARTED_AT.plusSeconds(10));
  }

  @Test
  @DisplayName("RESTING 중 PAUSE는 409로 거부하고 접속 확인을 갱신하지 않는다")
  void rejectsPauseDuringBreak() {
    FocusSession session = session(FocusSessionStatus.RESTING, STARTED_AT, 0);
    FocusRound round = mock(FocusRound.class);
    when(round.getId()).thenReturn(1L);
    when(round.getPlannedBreakSeconds()).thenReturn(300);
    FocusInterval openBreak = interval(FocusIntervalKind.BREAK, STARTED_AT, null);
    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(session));
    when(focusRoundRepository.findAllBySessionIdOrderByRoundNoAsc(SESSION_ID))
        .thenReturn(List.of(round));
    when(focusIntervalRepository.findAllByRoundIdInOrderByStartedAtAsc(List.of(1L)))
        .thenReturn(List.of(openBreak));

    Throwable thrown =
        catchThrowable(
            () ->
                service.changeStatus(
                    new ChangeFocusSessionStatusCommand(
                        USER_ID, SESSION_ID, FocusSessionAction.PAUSE)));

    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.INVALID_FOCUS_SESSION_STATE));
    verify(focusSessionRepository, never()).recordSuccessfulContact(any(), any());
    verify(outboxPublisher, never()).publish(any(), any());
  }

  @Test
  @DisplayName("last_seen_at부터 정확히 300초가 지나면 마지막 확인 시각까지 중단 정산한다")
  void finalizesSessionAtRecoveryDeadline() {
    service =
        new FocusStatusCommandService(
            focusSessionRepository,
            focusRoundRepository,
            focusIntervalRepository,
            outboxPublisher,
            userFocusSessionLockService,
            userRepository,
            Clock.fixed(Instant.parse("2026-10-06T01:05:00Z"), ZoneOffset.UTC));
    FocusSession session = session(FocusSessionStatus.FOCUSING, STARTED_AT, 0);
    FocusSession stoppedSession = session(FocusSessionStatus.STOPPED, STARTED_AT, 0);
    FocusSession stoppedVersionedSession = session(FocusSessionStatus.STOPPED, STARTED_AT, 1);
    FocusRound round = mock(FocusRound.class);
    when(round.getId()).thenReturn(1L);
    when(round.getPlannedFocusSeconds()).thenReturn(1500);
    FocusInterval openFocus = interval(FocusIntervalKind.FOCUS, STARTED_AT, null);
    FocusInterval closedFocus = interval(FocusIntervalKind.FOCUS, STARTED_AT, STARTED_AT);
    FocusRound endedRound = round(1, 1500, 300, null, STARTED_AT);
    prepare(session, round, openFocus);
    when(focusIntervalRepository.closeOpenInterval(1L, STARTED_AT)).thenReturn(1);
    when(focusIntervalRepository.findById(1L)).thenReturn(Optional.of(closedFocus));
    when(focusRoundRepository.markEnded(1L, STARTED_AT)).thenReturn(1);
    when(focusRoundRepository.findById(1L)).thenReturn(Optional.of(endedRound));
    when(focusSessionRepository.updateStatus(SESSION_ID, FocusSessionStatus.STOPPED, STARTED_AT))
        .thenReturn(1);
    when(focusSessionRepository.incrementEventVersion(SESSION_ID)).thenReturn(1);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(
            Optional.of(session),
            Optional.of(stoppedSession),
            Optional.of(stoppedVersionedSession));

    FocusSessionStatusChangeOutcome outcome =
        service.changeStatus(
            new ChangeFocusSessionStatusCommand(USER_ID, SESSION_ID, FocusSessionAction.PAUSE));

    assertThat(outcome.recoveryExpired()).isTrue();
    verify(focusSessionRepository).incrementEventVersion(SESSION_ID);
    verify(outboxPublisher).publish(stoppedVersionedSession, STARTED_AT.plusMinutes(5));
  }

  @Test
  @DisplayName("마지막 집중 종료 시 COMPLETE는 회차를 0으로 반환한다")
  void completesFinalCycleWithNoRemainingCycles() {
    FocusSession session = session(FocusSessionStatus.FOCUSING, STARTED_AT, 0);
    FocusSession awaitingSession = session(FocusSessionStatus.AWAITING_EXTENSION, STARTED_AT, 0);
    FocusSession completedSession = session(FocusSessionStatus.COMPLETED, STARTED_AT, 0);
    FocusSession completedVersionedSession = session(FocusSessionStatus.COMPLETED, STARTED_AT, 1);
    FocusRound round = round(3, 10, 300, null, null);
    FocusInterval openFocus = interval(FocusIntervalKind.FOCUS, STARTED_AT, null);
    FocusInterval closedFocus =
        interval(FocusIntervalKind.FOCUS, STARTED_AT, STARTED_AT.plusSeconds(10));
    FocusRound completedRound = round(3, 10, 300, STARTED_AT.plusSeconds(10), null);
    FocusRound endedRound =
        round(3, 10, 300, STARTED_AT.plusSeconds(10), STARTED_AT.plusSeconds(10));
    prepare(session, round, openFocus);
    when(focusIntervalRepository.closeOpenInterval(1L, STARTED_AT.plusSeconds(10))).thenReturn(1);
    when(focusIntervalRepository.findById(1L)).thenReturn(Optional.of(closedFocus));
    when(focusRoundRepository.markFocusCompleted(3L, STARTED_AT.plusSeconds(10))).thenReturn(1);
    when(focusRoundRepository.markEnded(3L, STARTED_AT.plusSeconds(10))).thenReturn(1);
    when(focusRoundRepository.findById(3L))
        .thenReturn(Optional.of(completedRound), Optional.of(endedRound));
    when(focusSessionRepository.updateStatus(
            SESSION_ID, FocusSessionStatus.AWAITING_EXTENSION, STARTED_AT.plusSeconds(10)))
        .thenReturn(1);
    when(focusSessionRepository.updateStatus(
            SESSION_ID, FocusSessionStatus.COMPLETED, STARTED_AT.plusSeconds(10)))
        .thenReturn(1);
    when(focusSessionRepository.incrementEventVersion(SESSION_ID)).thenReturn(1);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(
            Optional.of(session),
            Optional.of(awaitingSession),
            Optional.of(completedSession),
            Optional.of(completedVersionedSession));

    FocusSessionStatusChangeOutcome outcome =
        service.changeStatus(
            new ChangeFocusSessionStatusCommand(USER_ID, SESSION_ID, FocusSessionAction.COMPLETE));

    assertThat(outcome.result().status()).isEqualTo(FocusSessionStatus.COMPLETED);
    assertThat(outcome.result().currentCycle()).isEqualTo(3);
    assertThat(outcome.result().remainingCycles()).isZero();
    assertThat(outcome.result().phaseRemainingSeconds()).isNull();
    assertThat(outcome.result().phaseEndsAt()).isNull();
    verify(outboxPublisher).publish(completedVersionedSession, STARTED_AT.plusSeconds(10));
  }

  @Test
  @DisplayName("연장 집중 종료 시 기존 완료 시각을 유지하고 세션을 완료한다")
  void completesExtendedFocusWithoutRewritingFocusCompletedAt() {
    LocalDateTime completedAt = STARTED_AT.plusSeconds(10);
    FocusSession focusingSession = session(FocusSessionStatus.FOCUSING, STARTED_AT, 0);
    FocusSession awaitingSession = session(FocusSessionStatus.AWAITING_EXTENSION, STARTED_AT, 0);
    FocusSession completedSession = session(FocusSessionStatus.COMPLETED, STARTED_AT, 0);
    FocusSession completedVersionedSession = session(FocusSessionStatus.COMPLETED, STARTED_AT, 1);
    FocusRound extendedRound = round(3, 10, 300, STARTED_AT, null);
    FocusRound endedRound = round(3, 10, 300, STARTED_AT, completedAt);
    FocusInterval openFocus = interval(FocusIntervalKind.FOCUS, STARTED_AT, null);
    FocusInterval closedFocus = interval(FocusIntervalKind.FOCUS, STARTED_AT, completedAt);
    prepare(focusingSession, extendedRound, openFocus);
    when(focusIntervalRepository.closeOpenInterval(1L, completedAt)).thenReturn(1);
    when(focusIntervalRepository.findById(1L)).thenReturn(Optional.of(closedFocus));
    when(focusRoundRepository.markEnded(3L, completedAt)).thenReturn(1);
    when(focusRoundRepository.findById(3L)).thenReturn(Optional.of(endedRound));
    when(focusSessionRepository.updateStatus(
            SESSION_ID, FocusSessionStatus.AWAITING_EXTENSION, completedAt))
        .thenReturn(1);
    when(focusSessionRepository.updateStatus(SESSION_ID, FocusSessionStatus.COMPLETED, completedAt))
        .thenReturn(1);
    when(focusSessionRepository.incrementEventVersion(SESSION_ID)).thenReturn(1);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(
            Optional.of(focusingSession),
            Optional.of(awaitingSession),
            Optional.of(completedSession),
            Optional.of(completedVersionedSession));

    FocusSessionStatusChangeOutcome outcome =
        service.changeStatus(
            new ChangeFocusSessionStatusCommand(USER_ID, SESSION_ID, FocusSessionAction.COMPLETE));

    assertThat(outcome.result().previousStatus()).isEqualTo(FocusSessionStatus.AWAITING_EXTENSION);
    assertThat(outcome.result().status()).isEqualTo(FocusSessionStatus.COMPLETED);
    verify(focusRoundRepository, never()).markFocusCompleted(anyLong(), any());
    verify(focusSessionRepository)
        .updateStatus(SESSION_ID, FocusSessionStatus.AWAITING_EXTENSION, completedAt);
    verify(outboxPublisher).publish(completedVersionedSession, completedAt);
  }

  @Test
  @DisplayName("마지막 기본 집중이 끝난 세션은 같은 회차에 연장 시간을 더하고 FOCUS를 다시 시작한다")
  void extendsLastRoundAndPublishesOutbox() {
    LocalDateTime changedAt = STARTED_AT.plusSeconds(10);
    FocusSession awaitingSession = session(FocusSessionStatus.AWAITING_EXTENSION, STARTED_AT, 0);
    FocusSession focusingSession = session(FocusSessionStatus.FOCUSING, STARTED_AT, 0);
    FocusSession contactedSession = session(FocusSessionStatus.FOCUSING, changedAt, 1);
    FocusRound completedRound = round(3, 1500, 300, STARTED_AT, STARTED_AT);
    FocusRound extendedRound = round(3, 1800, 300, STARTED_AT, null);
    FocusInterval closedFocus =
        interval(FocusIntervalKind.FOCUS, STARTED_AT, STARTED_AT.plusSeconds(1500));

    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(
            Optional.of(awaitingSession),
            Optional.of(focusingSession),
            Optional.of(contactedSession));
    when(focusRoundRepository.findAllBySessionIdOrderByRoundNoAsc(SESSION_ID))
        .thenReturn(List.of(completedRound));
    when(focusIntervalRepository.findAllByRoundIdInOrderByStartedAtAsc(List.of(3L)))
        .thenReturn(List.of(closedFocus));
    when(focusRoundRepository.extendCompletedFocus(3L, 1500, 1800)).thenReturn(1);
    when(focusRoundRepository.findById(3L)).thenReturn(Optional.of(extendedRound));
    when(focusSessionRepository.updateStatus(SESSION_ID, FocusSessionStatus.FOCUSING, changedAt))
        .thenReturn(1);
    when(focusSessionRepository.recordSuccessfulContact(SESSION_ID, changedAt)).thenReturn(1);
    when(focusIntervalRepository.saveAndFlush(any(FocusInterval.class)))
        .thenAnswer(invocation -> invocation.<FocusInterval>getArgument(0));

    boolean recoveryExpired =
        service.extendSession(new ExtendFocusSessionCommand(USER_ID, SESSION_ID, 5));

    assertThat(recoveryExpired).isFalse();
    verify(focusRoundRepository).extendCompletedFocus(3L, 1500, 1800);
    verify(focusSessionRepository).updateStatus(SESSION_ID, FocusSessionStatus.FOCUSING, changedAt);
    verify(focusSessionRepository).recordSuccessfulContact(SESSION_ID, changedAt);
    verify(focusIntervalRepository)
        .saveAndFlush(
            org.mockito.ArgumentMatchers.argThat(
                interval ->
                    interval.getRoundId().equals(3L)
                        && interval.getKind() == FocusIntervalKind.FOCUS
                        && interval.getStartedAt().equals(changedAt)));
    verify(outboxPublisher).publish(contactedSession, changedAt);
  }

  @Test
  @DisplayName("연장 시간이 계획 집중시간의 정수 범위를 넘으면 INVALID_REQUEST로 거부한다")
  void rejectsExtensionWhenPlannedFocusSecondsOverflow() {
    FocusSession awaitingSession = session(FocusSessionStatus.AWAITING_EXTENSION, STARTED_AT, 0);
    FocusRound completedRound = round(3, Integer.MAX_VALUE, 300, STARTED_AT, STARTED_AT);

    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(Optional.of(awaitingSession));
    when(focusRoundRepository.findAllBySessionIdOrderByRoundNoAsc(SESSION_ID))
        .thenReturn(List.of(completedRound));
    when(focusIntervalRepository.findAllByRoundIdInOrderByStartedAtAsc(List.of(3L)))
        .thenReturn(List.of());

    Throwable thrown =
        catchThrowable(
            () -> service.extendSession(new ExtendFocusSessionCommand(USER_ID, SESSION_ID, 1)));

    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verify(focusRoundRepository, never()).extendCompletedFocus(anyLong(), anyInt(), anyInt());
    verify(focusSessionRepository, never()).recordSuccessfulContact(any(), any());
    verify(outboxPublisher, never()).publish(any(), any());
  }

  @Test
  @DisplayName("연장 대기 상태가 아니면 FOCUS_SESSION_EXTENSION_CONFLICT로 거부하고 접속을 갱신하지 않는다")
  void rejectsExtensionOutsideAwaitingState() {
    FocusSession focusingSession = session(FocusSessionStatus.FOCUSING, STARTED_AT, 0);
    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(Optional.of(focusingSession));

    Throwable thrown =
        catchThrowable(
            () -> service.extendSession(new ExtendFocusSessionCommand(USER_ID, SESSION_ID, 5)));

    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_EXTENSION_CONFLICT));
    verify(focusSessionRepository, never()).recordSuccessfulContact(any(), any());
    verify(outboxPublisher, never()).publish(any(), any());
  }

  @Test
  @DisplayName("복구 기한 만료 후 연장은 기존 접속 시각까지 정산하고 접속을 갱신하지 않는다")
  void settlesExpiredSessionWithoutRecordingExtensionContact() {
    LocalDateTime requestTime = STARTED_AT.plusSeconds(300);
    service =
        new FocusStatusCommandService(
            focusSessionRepository,
            focusRoundRepository,
            focusIntervalRepository,
            outboxPublisher,
            userFocusSessionLockService,
            userRepository,
            Clock.fixed(requestTime.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    FocusSession awaitingSession = session(FocusSessionStatus.AWAITING_EXTENSION, STARTED_AT, 0);
    FocusSession completedSession = session(FocusSessionStatus.COMPLETED, STARTED_AT, 0);
    FocusSession completedVersionedSession = session(FocusSessionStatus.COMPLETED, STARTED_AT, 1);
    List<FocusRound> completedRounds =
        List.of(
            round(1, 1500, 300, STARTED_AT, STARTED_AT),
            round(2, 1500, 300, STARTED_AT, STARTED_AT),
            round(3, 1500, 300, STARTED_AT, STARTED_AT));

    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID))
        .thenReturn(
            Optional.of(awaitingSession),
            Optional.of(completedSession),
            Optional.of(completedVersionedSession));
    when(focusRoundRepository.findAllBySessionIdOrderByRoundNoAsc(SESSION_ID))
        .thenReturn(completedRounds);
    when(focusIntervalRepository.findAllByRoundIdInOrderByStartedAtAsc(List.of(1L, 2L, 3L)))
        .thenReturn(List.of());
    when(focusSessionRepository.updateStatus(SESSION_ID, FocusSessionStatus.COMPLETED, STARTED_AT))
        .thenReturn(1);
    when(focusSessionRepository.incrementEventVersion(SESSION_ID)).thenReturn(1);

    boolean recoveryExpired =
        service.extendSession(new ExtendFocusSessionCommand(USER_ID, SESSION_ID, 5));

    assertThat(recoveryExpired).isTrue();
    verify(focusSessionRepository, never()).recordSuccessfulContact(any(), any());
    verify(focusRoundRepository, never()).extendCompletedFocus(anyLong(), anyInt(), anyInt());
    verify(outboxPublisher).publish(completedVersionedSession, requestTime);
  }

  private void prepare(FocusSession session, FocusRound round, FocusInterval openInterval) {
    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(session));
    when(focusRoundRepository.findAllBySessionIdOrderByRoundNoAsc(SESSION_ID))
        .thenReturn(List.of(round));
    when(focusIntervalRepository.findAllByRoundIdInOrderByStartedAtAsc(List.of(round.getId())))
        .thenReturn(List.of(openInterval));
  }

  private static FocusSession session(
      FocusSessionStatus status, LocalDateTime lastSeenAt, long eventVersion) {
    FocusSession session = mock(FocusSession.class);
    lenient().when(session.getId()).thenReturn(SESSION_ID);
    lenient().when(session.getUserId()).thenReturn(USER_ID);
    lenient().when(session.getStatus()).thenReturn(status);
    lenient().when(session.getLastSeenAt()).thenReturn(lastSeenAt);
    lenient().when(session.getEventVersion()).thenReturn(eventVersion);
    lenient().when(session.getRepeatCount()).thenReturn(3);
    lenient().when(session.getFocusSeconds()).thenReturn(1500);
    lenient().when(session.getBreakSeconds()).thenReturn(300);
    return session;
  }

  private static FocusRound round(
      int roundNo,
      int focusSeconds,
      int breakSeconds,
      LocalDateTime focusCompletedAt,
      LocalDateTime endedAt) {
    FocusRound round = mock(FocusRound.class);
    lenient().when(round.getId()).thenReturn((long) roundNo);
    lenient().when(round.getRoundNo()).thenReturn(roundNo);
    lenient().when(round.getPlannedFocusSeconds()).thenReturn(focusSeconds);
    lenient().when(round.getPlannedBreakSeconds()).thenReturn(breakSeconds);
    lenient().when(round.getStartedAt()).thenReturn(STARTED_AT);
    lenient().when(round.getFocusCompletedAt()).thenReturn(focusCompletedAt);
    lenient().when(round.getEndedAt()).thenReturn(endedAt);
    return round;
  }

  private static FocusInterval interval(
      FocusIntervalKind kind, LocalDateTime startedAt, LocalDateTime endedAt) {
    FocusInterval interval = mock(FocusInterval.class);
    lenient().when(interval.getId()).thenReturn(1L);
    lenient().when(interval.getRoundId()).thenReturn(1L);
    lenient().when(interval.getKind()).thenReturn(kind);
    lenient().when(interval.getStartedAt()).thenReturn(startedAt);
    lenient().when(interval.getEndedAt()).thenReturn(endedAt);
    return interval;
  }
}
