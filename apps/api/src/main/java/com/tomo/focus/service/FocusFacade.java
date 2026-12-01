package com.tomo.focus.service;

import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.service.command.LinkFocusSessionTodoCommand;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import com.tomo.todo.service.TodoFocusQueryService;
import com.tomo.todo.service.model.TodoFocusAccess;
import com.tomo.user.service.UserFocusSessionLockService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 집중 세션 생성과 관련 도메인 검증을 조정한다. */
@Service
public class FocusFacade {
  private final FocusCommandService focusCommandService;
  private final TodoFocusQueryService todoFocusQueryService;
  private final UserFocusSessionLockService userFocusSessionLockService;

  /**
   * 집중 세션, To-do 검증 및 사용자 잠금 서비스를 주입받는다.
   *
   * @param focusCommandService 집중 세션 생성 서비스
   * @param todoFocusQueryService 집중 세션 연결용 To-do 조회 계약
   * @param userFocusSessionLockService 사용자별 집중 세션 요청 잠금 서비스
   */
  public FocusFacade(
      FocusCommandService focusCommandService,
      TodoFocusQueryService todoFocusQueryService,
      UserFocusSessionLockService userFocusSessionLockService) {
    this.focusCommandService = focusCommandService;
    this.todoFocusQueryService = todoFocusQueryService;
    this.userFocusSessionLockService = userFocusSessionLockService;
  }

  /**
   * 인증된 사용자의 집중 세션을 시작한다.
   *
   * @param command 집중 세션 시작 입력 값
   * @return 생성된 집중 세션의 문자열 기본 키
   * @throws BusinessException 인증 정보가 없거나 To-do 접근 권한 또는 입력값이 유효하지 않은 경우
   */
  @Transactional
  public FocusSessionResult startSession(StartFocusSessionCommand command) {
    if (command == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    if (command.userId() == null || command.userId().isBlank()) {
      throw new BusinessException(AuthErrorCode.INVALID_ACCESS_TOKEN);
    }
    FocusCommandService.validateStartCommand(command);

    if (!userFocusSessionLockService.lockUser(command.userId())) {
      throw new BusinessException(FocusErrorCode.FOCUS_SESSION_CREATE_FORBIDDEN);
    }
    if (command.todoId() != null) {
      TodoFocusAccess todoFocusAccess =
          todoFocusQueryService.getTodoFocusAccess(command.userId(), command.todoId());
      if (todoFocusAccess == TodoFocusAccess.NOT_FOUND) {
        throw new BusinessException(FocusErrorCode.TODO_NOT_FOUND);
      }
      if (todoFocusAccess == TodoFocusAccess.FORBIDDEN) {
        throw new BusinessException(FocusErrorCode.TODO_ACCESS_FORBIDDEN);
      }
    }
    return focusCommandService.startSession(command);
  }

  /**
   * 인증된 사용자의 집중 세션에 소유한 To-do를 연결한다.
   *
   * @param command 집중 세션과 연결할 To-do 입력 값
   * @return To-do 연결 후 집중 세션 정보
   * @throws BusinessException 세션이 없거나 권한이 없거나 To-do 접근이 불가능하거나 세션이 종료된 경우
   */
  @Transactional
  public FocusSessionTodoLinkResult linkTodo(LinkFocusSessionTodoCommand command) {
    if (command == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    if (command.userId() == null || command.userId().isBlank()) {
      throw new BusinessException(AuthErrorCode.INVALID_ACCESS_TOKEN);
    }
    FocusSessionTodoLinkResult sessionResult = focusCommandService.getSessionForTodoLink(command);
    TodoFocusAccess todoFocusAccess =
        todoFocusQueryService.getTodoFocusAccess(command.userId(), command.todoId());
    if (todoFocusAccess == TodoFocusAccess.NOT_FOUND) {
      throw new BusinessException(FocusErrorCode.TODO_NOT_FOUND);
    }
    if (todoFocusAccess == TodoFocusAccess.FORBIDDEN) {
      throw new BusinessException(FocusErrorCode.FOCUS_SESSION_TODO_LINK_FORBIDDEN);
    }
    focusCommandService.linkTodo(command);
    return sessionResult;
  }
}
