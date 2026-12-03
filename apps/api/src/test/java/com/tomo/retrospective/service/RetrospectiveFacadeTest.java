package com.tomo.retrospective.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.service.FocusReflectionSessionQueryService;
import com.tomo.focus.service.model.FocusSessionReflectionAccess;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.service.command.CreateFocusReflectionCommand;
import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RetrospectiveFacadeTest {
  private static final String USER_ID = "user-id";
  private static final String SESSION_ID = "session_01J9ABCDEF";

  @Mock private RetrospectiveCommandService retrospectiveCommandService;
  @Mock private FocusReflectionSessionQueryService focusReflectionSessionQueryService;

  private RetrospectiveFacade facade;

  @BeforeEach
  void setUp() {
    facade =
        new RetrospectiveFacade(retrospectiveCommandService, focusReflectionSessionQueryService);
  }

  @Test
  @DisplayName("본인의 종료된 집중 세션이면 회고 작성 서비스에 위임하고 결과를 반환한다")
  void delegatesReflectionCreationWhenSessionAvailable() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(
            USER_ID,
            SESSION_ID,
            4,
            List.of(FocusDistractionCode.SMARTPHONE_SNS),
            "택배 도착",
            "계획한 내용을 대부분 완료했다.");
    when(focusReflectionSessionQueryService.getSessionForReflection(USER_ID, SESSION_ID))
        .thenReturn(FocusSessionReflectionAccess.AVAILABLE);
    when(retrospectiveCommandService.createReflection(command))
        .thenReturn(new FocusReflectionCreateResult(1L));

    // when
    FocusReflectionCreateResult result = facade.createReflection(command);

    // then
    assertThat(result.recordId()).isEqualTo(1L);
    verify(focusReflectionSessionQueryService).getSessionForReflection(USER_ID, SESSION_ID);
    verify(retrospectiveCommandService).createReflection(command);
  }

  @Test
  @DisplayName("다른 사용자의 집중 세션이면 FOCUS_RECORD_CREATE_FORBIDDEN 예외를 던진다")
  void throwsForbiddenWhenSessionOwnedByAnotherUser() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 4, null, null, null);
    when(focusReflectionSessionQueryService.getSessionForReflection(USER_ID, SESSION_ID))
        .thenReturn(FocusSessionReflectionAccess.FORBIDDEN);

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_CREATE_FORBIDDEN));
    verifyNoInteractions(retrospectiveCommandService);
  }

  @Test
  @DisplayName("집중 세션이 종료되지 않았으면 FOCUS_SESSION_NOT_COMPLETED 예외를 전파한다")
  void propagatesConflictWhenSessionNotCompleted() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 4, null, null, null);
    when(focusReflectionSessionQueryService.getSessionForReflection(USER_ID, SESSION_ID))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_NOT_COMPLETED));

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_NOT_COMPLETED));
    verifyNoInteractions(retrospectiveCommandService);
  }

  @Test
  @DisplayName("집중 세션이 존재하지 않으면 FOCUS_SESSION_NOT_FOUND 예외를 전파한다")
  void propagatesNotFoundWhenSessionMissing() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 4, null, null, null);
    when(focusReflectionSessionQueryService.getSessionForReflection(USER_ID, SESSION_ID))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_NOT_FOUND));

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.FOCUS_SESSION_NOT_FOUND));
    verifyNoInteractions(retrospectiveCommandService);
  }

  @Test
  @DisplayName("command가 null이면 INVALID_REQUEST 예외를 던진다")
  void rejectsNullCommand() {
    // given
    CreateFocusReflectionCommand command = null;

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusReflectionSessionQueryService, retrospectiveCommandService);
  }

  @Test
  @DisplayName("인증 사용자 ID가 비어 있으면 INVALID_ACCESS_TOKEN 예외를 던진다")
  void rejectsBlankUserId() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(" ", SESSION_ID, 4, null, null, null);

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));
    verifyNoInteractions(focusReflectionSessionQueryService, retrospectiveCommandService);
  }

  @Test
  @DisplayName("입력값 검증에 실패하면 세션 조회 전에 INVALID_REQUEST 예외를 던진다")
  void validatesCommandBeforeQueryingSession() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 6, null, null, null);

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusReflectionSessionQueryService, retrospectiveCommandService);
  }
}
