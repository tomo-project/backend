package com.tomo.focus.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.todo.service.TodoFocusQueryService;
import com.tomo.todo.service.model.TodoFocusAccess;
import com.tomo.user.service.UserFocusSessionLockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FocusFacadeTest {
  private static final String USER_ID = "user-id";

  @Mock private FocusCommandService focusCommandService;
  @Mock private TodoFocusQueryService todoFocusQueryService;
  @Mock private UserFocusSessionLockService userFocusSessionLockService;

  private FocusFacade focusFacade;

  @BeforeEach
  void setUp() {
    focusFacade =
        new FocusFacade(focusCommandService, todoFocusQueryService, userFocusSessionLockService);
  }

  @Test
  @DisplayName("To-do가 없는 요청은 사용자 잠금 후 집중 세션 생성을 요청한다")
  void startsSessionWithoutTodo() {
    // given
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, null);
    FocusSessionResult expected = new FocusSessionResult("session_01J9ABCDEF");
    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(focusCommandService.startSession(command)).thenReturn(expected);

    // when
    FocusSessionResult result = focusFacade.startSession(command);

    // then
    assertThat(result).isEqualTo(expected);
    verify(userFocusSessionLockService).lockUser(USER_ID);
    verify(focusCommandService).startSession(command);
    verifyNoInteractions(todoFocusQueryService);
  }

  @Test
  @DisplayName("다른 사용자의 To-do는 TODO_ACCESS_FORBIDDEN으로 거부한다")
  void rejectsTodoOwnedByAnotherUser() {
    // given
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, 1L);
    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(todoFocusQueryService.getTodoFocusAccess(USER_ID, 1L))
        .thenReturn(TodoFocusAccess.FORBIDDEN);

    // when
    Throwable thrown = catchThrowable(() -> focusFacade.startSession(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusErrorCode.TODO_ACCESS_FORBIDDEN));
  }

  @Test
  @DisplayName("없는 To-do는 TODO_NOT_FOUND로 거부한다")
  void rejectsMissingTodo() {
    // given
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, 1L);
    when(userFocusSessionLockService.lockUser(USER_ID)).thenReturn(true);
    when(todoFocusQueryService.getTodoFocusAccess(USER_ID, 1L))
        .thenReturn(TodoFocusAccess.NOT_FOUND);

    // when
    Throwable thrown = catchThrowable(() -> focusFacade.startSession(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(FocusErrorCode.TODO_NOT_FOUND));
  }
}
