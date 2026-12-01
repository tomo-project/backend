package com.tomo.focus.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import java.util.List;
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
      List.of(FocusSessionStatus.FOCUSING, FocusSessionStatus.RESTING, FocusSessionStatus.PAUSED);

  @Mock private FocusSessionRepository focusSessionRepository;

  private FocusCommandService focusCommandService;

  @BeforeEach
  void setUp() {
    focusCommandService = new FocusCommandService(focusSessionRepository);
  }

  @Test
  @DisplayName("유효한 설정으로 세션을 시작하면 공개 문자열 ID를 반환하고 분을 초로 저장한다")
  void startsSessionAndConvertsMinutesToSeconds() {
    // given
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, null);
    when(focusSessionRepository.existsByUserIdAndStatusIn(USER_ID, activeStatuses))
        .thenReturn(false);
    when(focusSessionRepository.saveAndFlush(any(FocusSession.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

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
}
