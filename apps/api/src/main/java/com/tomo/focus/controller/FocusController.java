package com.tomo.focus.controller;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.common.response.CommonResponse;
import com.tomo.focus.controller.docs.FocusApiDocs;
import com.tomo.focus.dto.request.FocusSessionExtensionRequest;
import com.tomo.focus.dto.request.FocusSessionStartRequest;
import com.tomo.focus.dto.request.FocusSessionStatusUpdateRequest;
import com.tomo.focus.dto.request.FocusSessionTodoLinkRequest;
import com.tomo.focus.dto.response.FocusSessionActiveResponse;
import com.tomo.focus.dto.response.FocusSessionDetailResponse;
import com.tomo.focus.dto.response.FocusSessionListResponse;
import com.tomo.focus.dto.response.FocusSessionStartResponse;
import com.tomo.focus.dto.response.FocusSessionStatusUpdateResponse;
import com.tomo.focus.dto.response.FocusSessionTodoLinkResponse;
import com.tomo.focus.service.FocusFacade;
import com.tomo.focus.service.command.ChangeFocusSessionStatusCommand;
import com.tomo.focus.service.command.ExtendFocusSessionCommand;
import com.tomo.focus.service.command.LinkFocusSessionTodoCommand;
import com.tomo.focus.service.model.ActiveFocusSessionResult;
import com.tomo.focus.service.model.FocusSessionDetailResult;
import com.tomo.focus.service.model.FocusSessionListResult;
import com.tomo.focus.service.model.FocusSessionPeriod;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.focus.service.model.FocusSessionStatusChangeResult;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import com.tomo.focus.service.query.FocusSessionListQuery;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 집중 세션 API를 처리한다. */
@RestController
@RequestMapping("/api/v1/focus-sessions")
public class FocusController implements FocusApiDocs {
  private static final Logger LOG = LoggerFactory.getLogger(FocusController.class);

  private final FocusFacade focusFacade;

  /**
   * 집중 세션 업무를 처리하는 Facade를 주입받는다.
   *
   * @param focusFacade 집중 세션 Facade
   */
  public FocusController(FocusFacade focusFacade) {
    this.focusFacade = focusFacade;
  }

  /**
   * 인증된 사용자의 활성 집중 세션을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param request HTTP 요청
   * @return 활성 집중 세션 정보와 서버 시각, 또는 활성 세션이 없으면 session이 null인 응답
   */
  @Override
  @GetMapping("/active")
  public CommonResponse<FocusSessionActiveResponse> getActiveFocusSession(
      @AuthenticationPrincipal String userId, HttpServletRequest request) {
    ActiveFocusSessionResult result = focusFacade.findActiveSession(userId);
    LOG.debug("활성 집중 세션 조회 완료");
    return CommonResponse.success(FocusSessionActiveResponse.from(result), request.getRequestId());
  }

  /**
   * 인증된 사용자의 기간 내 종료된 집중 세션 목록을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param period 조회 기간 단위 (DAY, WEEK, MONTH). todoId가 있을 때 생략하면 전체 기간 조회
   * @param date 조회할 기간에 포함되는 기준일 (미전달 시 오늘)
   * @param todoId 특정 To-do에 연결된 세션만 조회할 To-do ID (선택)
   * @param page 페이지 번호(0부터 시작, 미전달 시 0)
   * @param size 페이지 크기 (미전달 시 20)
   * @param request HTTP 요청
   * @return 집중 세션 목록 페이지 응답
   */
  @Override
  @GetMapping("/sessionList")
  public CommonResponse<FocusSessionListResponse> getFocusSessionList(
      @AuthenticationPrincipal String userId,
      @RequestParam(value = "period", required = false) FocusSessionPeriod period,
      @RequestParam(value = "date", required = false) LocalDate date,
      @RequestParam(value = "todoId", required = false) Long todoId,
      @RequestParam(value = "page", required = false) Integer page,
      @RequestParam(value = "size", required = false) Integer size,
      HttpServletRequest request) {
    if ((period == null && todoId == null)
        || (period == null && date != null)
        || (todoId != null && todoId <= 0)) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    FocusSessionListQuery query =
        new FocusSessionListQuery(userId, period, date, todoId, page, size);
    FocusSessionListResult result = focusFacade.getSessionList(query);
    LOG.debug("집중 세션 목록 조회 완료");
    return CommonResponse.success(FocusSessionListResponse.from(result), request.getRequestId());
  }

  /**
   * 인증된 사용자의 종료된 집중 세션 상세 결과를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param request HTTP 요청
   * @return 집중 세션 상세 조회 응답
   */
  @Override
  @GetMapping("/sessionList/{sessionId}")
  public CommonResponse<FocusSessionDetailResponse> getFocusSessionDetail(
      @AuthenticationPrincipal String userId,
      @PathVariable String sessionId,
      HttpServletRequest request) {
    FocusSessionDetailResult result = focusFacade.getSessionDetail(userId, sessionId);
    LOG.debug("집중 세션 상세 조회 완료");
    return CommonResponse.success(FocusSessionDetailResponse.from(result), request.getRequestId());
  }

  /**
   * 인증된 사용자의 집중 세션을 시작한다.
   *
   * @param userId 인증된 사용자 ID
   * @param requestBody 집중 세션 설정
   * @param request HTTP 요청
   * @return 생성된 집중 세션 ID와 요청 메타데이터
   * @throws BusinessException 요청 본문이 없거나 입력값이 유효하지 않은 경우
   */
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
    LOG.debug("집중 세션 시작 완료");
    return CommonResponse.success(FocusSessionStartResponse.from(result), request.getRequestId());
  }

  /**
   * 집중 세션에 To-do를 연결한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 연결할 To-do ID
   * @param request HTTP 요청
   * @return To-do 연결 후 집중 세션 정보와 요청 메타데이터
   * @throws BusinessException 요청 본문이 없거나 세션·To-do 연결이 유효하지 않은 경우
   */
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
    LOG.debug("집중 세션 To-do 연결 완료");
    return CommonResponse.success(
        FocusSessionTodoLinkResponse.from(result), request.getRequestId());
  }

  /**
   * 집중 세션의 상태를 요청된 동작으로 변경한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 상태 변경 동작
   * @param request HTTP 요청
   * @return 변경된 상태와 서버 기준 타이머 정보
   * @throws BusinessException 요청 본문이 없거나 상태 변경 요청이 유효하지 않은 경우
   */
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
    LOG.debug("집중 세션 상태 변경 완료");
    return CommonResponse.success(
        FocusSessionStatusUpdateResponse.from(result), request.getRequestId());
  }

  /**
   * 집중 세션의 마지막 기본 회차 집중시간을 연장한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 연장 시간 요청
   * @param request HTTP 요청
   * @return 성공 여부와 요청 메타데이터
   * @throws BusinessException 요청 본문이 없거나 연장 요청이 유효하지 않은 경우
   */
  @Override
  @PostMapping("/{sessionId}/extension")
  public CommonResponse<Void> extendFocusSession(
      @AuthenticationPrincipal String userId,
      @PathVariable String sessionId,
      @Valid @RequestBody(required = false) FocusSessionExtensionRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    focusFacade.extendSession(
        new ExtendFocusSessionCommand(userId, sessionId, requestBody.extensionMinute()));
    LOG.debug("집중 세션 시간 연장 완료");
    return CommonResponse.successWithoutData(request.getRequestId());
  }
}
