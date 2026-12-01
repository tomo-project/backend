package com.tomo.focus.controller;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.common.response.CommonResponse;
import com.tomo.focus.controller.docs.FocusApiDocs;
import com.tomo.focus.dto.request.FocusSessionStartRequest;
import com.tomo.focus.dto.request.FocusSessionStatusUpdateRequest;
import com.tomo.focus.dto.request.FocusSessionTodoLinkRequest;
import com.tomo.focus.dto.response.FocusSessionStartResponse;
import com.tomo.focus.dto.response.FocusSessionStatusUpdateResponse;
import com.tomo.focus.dto.response.FocusSessionTodoLinkResponse;
import com.tomo.focus.service.FocusFacade;
import com.tomo.focus.service.command.ChangeFocusSessionStatusCommand;
import com.tomo.focus.service.command.LinkFocusSessionTodoCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.focus.service.model.FocusSessionStatusChangeResult;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 집중 세션 API를 처리한다. */
@RestController
@RequestMapping("/api/v1/focus-sessions")
public class FocusController implements FocusApiDocs {
  private final FocusFacade focusFacade;

  /**
   * 집중 세션 업무를 처리하는 Facade를 주입받는다.
   *
   * @param focusFacade 집중 세션 Facade
   */
  public FocusController(FocusFacade focusFacade) {
    this.focusFacade = focusFacade;
  }

  @Override
  @PostMapping
  public CommonResponse<FocusSessionStartResponse> startFocusSession(
      @AuthenticationPrincipal String userId,
      @Valid @RequestBody(required = false) FocusSessionStartRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    FocusSessionResult result = focusFacade.startSession(requestBody.toCommand(userId));
    return CommonResponse.success(FocusSessionStartResponse.from(result), request.getRequestId());
  }

  @Override
  @PatchMapping("/{sessionId}/todo")
  public CommonResponse<FocusSessionTodoLinkResponse> linkFocusSessionTodo(
      @AuthenticationPrincipal String userId,
      @PathVariable String sessionId,
      @Valid @RequestBody(required = false) FocusSessionTodoLinkRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    LinkFocusSessionTodoCommand command =
        new LinkFocusSessionTodoCommand(userId, sessionId, requestBody.todoId());
    FocusSessionTodoLinkResult result = focusFacade.linkTodo(command);
    return CommonResponse.success(
        FocusSessionTodoLinkResponse.from(result), request.getRequestId());
  }

  @Override
  @PatchMapping("/{sessionId}/status")
  public CommonResponse<FocusSessionStatusUpdateResponse> updateFocusSessionStatus(
      @AuthenticationPrincipal String userId,
      @PathVariable String sessionId,
      @Valid @RequestBody(required = false) FocusSessionStatusUpdateRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    FocusSessionStatusChangeResult result =
        focusFacade.changeStatus(
            new ChangeFocusSessionStatusCommand(userId, sessionId, requestBody.action()));
    return CommonResponse.success(
        FocusSessionStatusUpdateResponse.from(result), request.getRequestId());
  }
}
