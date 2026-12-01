package com.tomo.focus.controller;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.common.response.CommonResponse;
import com.tomo.focus.controller.docs.FocusApiDocs;
import com.tomo.focus.dto.request.FocusSessionStartRequest;
import com.tomo.focus.dto.response.FocusSessionStartResponse;
import com.tomo.focus.service.FocusFacade;
import com.tomo.focus.service.model.FocusSessionResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
}
