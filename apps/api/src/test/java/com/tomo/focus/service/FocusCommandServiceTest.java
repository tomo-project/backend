package com.tomo.focus.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.entity.FocusInterval;
import com.tomo.focus.entity.FocusIntervalKind;
import com.tomo.focus.entity.FocusRound;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.repository.FocusIntervalRepository;
import com.tomo.focus.repository.FocusRoundRepository;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.command.LinkFocusSessionTodoCommand;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FocusCommandServiceTest {
  private static final String USER_ID = "user-id";
  private final List<FocusSessionStatus> activeStatuses =
      List.of(
          FocusSessionStatus.FOCUSING,
          FocusSessionStatus.RESTING,
          FocusSessionStatus.PAUSED,
          FocusSessionStatus.AWAITING_EXTENSION);

  @Mock private FocusSessionRepository focusSessionRepository;
  @Mock private FocusRoundRepository focusRoundRepository;
  @Mock private FocusIntervalRepository focusIntervalRepository;
  @Mock private FocusSessionOutboxPublisher outboxPublisher;

  private FocusCommandService focusCommandService;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-10-06T01:00:00Z"), ZoneOffset.UTC);
    focusCommandService =
        new FocusCommandService(
            focusSessionRepository,
            focusRoundRepository,
            focusIntervalRepository,
            outboxPublisher,
            clock);
  }

  @Test
  @DisplayName("유효한 설정으로 세션을 시작하면 공개 문자열 ID를 반환하고 분을 초로 저장한다")
  void startsSessionAndConvertsMinutesToSeconds() {
    // given
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, null);
    AtomicReference<FocusSession> savedSessionReference = new AtomicReference<>();
    when(focusSessionRepository.existsByUserIdAndStatusIn(USER_ID, activeStatuses))
        .thenReturn(false);
    when(focusSessionRepository.saveAndFlush(any(FocusSession.class)))
        .thenAnswer(
            invocation -> {
              FocusSession savedSession = invocation.<FocusSession>getArgument(0);
              savedSessionReference.set(savedSession);
              return savedSession;
            });
    when(focusSessionRepository.recordSuccessfulContact(
            any(String.class), any(LocalDateTime.class)))
        .thenReturn(1);
    when(focusSessionRepository.findById(any(String.class)))
        .thenAnswer(invocation -> Optional.of(savedSessionReference.get()));
    when(focusRoundRepository.saveAndFlush(any(FocusRound.class)))
        .thenAnswer(invocation -> invocation.<FocusRound>getArgument(0));

    // when
    FocusSessionResult result = focusCommandService.startSession(command);

    // then
    ArgumentCaptor<FocusSession> sessionCaptor = ArgumentCaptor.forClass(FocusSession.class);
    verify(focusSessionRepository).saveAndFlush(sessionCaptor.capture());
    FocusSession saved = sessionCaptor.getValue();
    assertThat(result.sessionId()).startsWith("session_");
    assertThat(result.sessionId()).isEqualTo(saved.getId());
    assertThat(saved.getFocusSeconds()).isEqualTo(1500);
    assertThat(saved.getBreakSeconds()).isEqualTo(300);
    assertThat(saved.getRepeatCount()).isEqualTo(4);
    assertThat(saved.getStatus()).isEqualTo(FocusSessionStatus.FOCUSING);
    ArgumentCaptor<FocusRound> roundCaptor = ArgumentCaptor.forClass(FocusRound.class);
    verify(focusRoundRepository).saveAndFlush(roundCaptor.capture());
    FocusRound firstRound = roundCaptor.getValue();
    assertThat(firstRound.getSessionId()).isEqualTo(saved.getId());
    assertThat(firstRound.getRoundNo()).isEqualTo(1);
    assertThat(firstRound.getPlannedFocusSeconds()).isEqualTo(1500);
    assertThat(firstRound.getPlannedBreakSeconds()).isEqualTo(300);
    assertThat(firstRound.getStartedAt()).isEqualTo(saved.getStartedAt());
    ArgumentCaptor<FocusInterval> intervalCaptor = ArgumentCaptor.forClass(FocusInterval.class);
    verify(focusIntervalRepository).saveAndFlush(intervalCaptor.capture());
    FocusInterval firstInterval = intervalCaptor.getValue();
    assertThat(firstInterval.getKind()).isEqualTo(FocusIntervalKind.FOCUS);
    assertThat(firstInterval.getStartedAt()).isEqualTo(saved.getStartedAt());
  }

  @Test
  @DisplayName("이미 활성 세션이 있으면 FOCUS_SESSION_ALREADY_ACTIVE로 거부한다")
  void rejectsWhenSessionAlreadyActive() {
    // given
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, null);
    when(focusSessionRepository.existsByUserIdAndStatusIn(USER_ID, activeStatuses))
        .thenReturn(true);

    // when
    Throwable thrown = catchThrowable(() -> focusCommandService.startSession(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_ALREADY_ACTIVE));
    verify(focusSessionRepository, never()).saveAndFlush(any(FocusSession.class));
    verify(focusRoundRepository, never()).saveAndFlush(any(FocusRound.class));
    verify(focusIntervalRepository, never()).saveAndFlush(any(FocusInterval.class));
  }

  @Test
  @DisplayName("저장 가능한 초 범위를 넘는 집중시간은 INVALID_REQUEST로 거부한다")
  void rejectsFocusMinutesBeyondStoredSecondsRange() {
    // when
    Throwable thrown =
        catchThrowable(
            () ->
                FocusCommandService.validateStartCommand(
                    new StartFocusSessionCommand(USER_ID, 35_791_395, 0, 1, null)));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
  }

  @Test
  @DisplayName("소유자의 진행 중 세션은 To-do 연결 응답에 필요한 값으로 조회한다")
  void getsOwnedActiveSessionForTodoLink() {
    // given
    LinkFocusSessionTodoCommand command =
        new LinkFocusSessionTodoCommand(USER_ID, "session_01J9ABCDEF", 1L);
    FocusSession session =
        new FocusSession(
            command.sessionId(), USER_ID, null, 4, 1500, 300, LocalDateTime.of(2026, 10, 6, 1, 0));
    when(focusSessionRepository.findByIdForUpdate(command.sessionId()))
        .thenReturn(Optional.of(session));

    // when
    FocusSessionTodoLinkResult result = focusCommandService.getSessionForTodoLink(command);

    // then
    assertThat(result.sessionId()).isEqualTo(command.sessionId());
    assertThat(result.status()).isEqualTo(FocusSessionStatus.FOCUSING);
    assertThat(result.focusMinutes()).isEqualTo(25);
    assertThat(result.breakMinutes()).isEqualTo(5);
    assertThat(result.repeatCount()).isEqualTo(4);
    assertThat(result.startedAt().getOffset()).isEqualTo(ZoneOffset.UTC);
  }

  @Test
  @DisplayName("존재하지 않는 집중 세션은 FOCUS_SESSION_NOT_FOUND로 거부한다")
  void rejectsMissingSessionForTodoLink() {
    // given
    LinkFocusSessionTodoCommand command =
        new LinkFocusSessionTodoCommand(USER_ID, "missing-session", 1L);
    when(focusSessionRepository.findByIdForUpdate(command.sessionId()))
        .thenReturn(Optional.empty());

    // when
    Throwable thrown = catchThrowable(() -> focusCommandService.getSessionForTodoLink(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_NOT_FOUND));
  }

  @Test
  @DisplayName("다른 사용자의 집중 세션은 FOCUS_SESSION_TODO_LINK_FORBIDDEN으로 거부한다")
  void rejectsSessionOwnedByAnotherUserForTodoLink() {
    // given
    LinkFocusSessionTodoCommand command =
        new LinkFocusSessionTodoCommand(USER_ID, "session_01J9ABCDEF", 1L);
    FocusSession session =
        new FocusSession(
            command.sessionId(),
            "another-user",
            null,
            4,
            1500,
            300,
            LocalDateTime.now(ZoneOffset.UTC));
    when(focusSessionRepository.findByIdForUpdate(command.sessionId()))
        .thenReturn(Optional.of(session));

    // when
    Throwable thrown = catchThrowable(() -> focusCommandService.getSessionForTodoLink(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_TODO_LINK_FORBIDDEN));
  }

  @Test
  @DisplayName("To-do 연결 시 접속 시각·이벤트 버전 갱신과 Outbox 발행을 함께 수행한다")
  void linksTodoAndPublishesContactOutbox() {
    // given
    LinkFocusSessionTodoCommand command =
        new LinkFocusSessionTodoCommand(USER_ID, "session_01J9ABCDEF", 1L);
    LocalDateTime now = LocalDateTime.of(2026, 10, 6, 1, 0);
    FocusSession updatedSession =
        new FocusSession(command.sessionId(), USER_ID, 1L, 4, 1500, 300, now);
    when(focusSessionRepository.updateTodoId(
            command.sessionId(),
            USER_ID,
            1L,
            now,
            List.of(FocusSessionStatus.COMPLETED, FocusSessionStatus.STOPPED)))
        .thenReturn(1);
    when(focusSessionRepository.recordSuccessfulContact(command.sessionId(), now)).thenReturn(1);
    when(focusSessionRepository.findById(command.sessionId()))
        .thenReturn(Optional.of(updatedSession));

    // when
    focusCommandService.linkTodo(command);

    // then
    verify(focusSessionRepository).recordSuccessfulContact(command.sessionId(), now);
    verify(outboxPublisher).publish(updatedSession, now);
  }
}
