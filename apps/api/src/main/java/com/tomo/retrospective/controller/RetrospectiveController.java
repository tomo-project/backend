package com.tomo.retrospective.controller;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.retrospective.controller.docs.RetrospectiveApiDocs;
import com.tomo.retrospective.dto.request.FocusReflectionCreateRequest;
import com.tomo.retrospective.dto.request.FocusReflectionUpdateRequest;
import com.tomo.retrospective.dto.response.FocusReflectionCreateResponse;
import com.tomo.retrospective.dto.response.FocusReflectionDetailResponse;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.service.RetrospectiveFacade;
import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 집중 회고 API를 처리한다. */
@RestController
@RequestMapping("/api/v1/focus-records")
public class RetrospectiveController implements RetrospectiveApiDocs {
  private static final Logger LOG = LoggerFactory.getLogger(RetrospectiveController.class);

  private final RetrospectiveFacade retrospectiveFacade;

  /**
   * 집중 회고 업무를 처리하는 Facade를 주입받는다.
   *
   * @param retrospectiveFacade 집중 회고 Facade
   */
  public RetrospectiveController(RetrospectiveFacade retrospectiveFacade) {
    this.retrospectiveFacade = retrospectiveFacade;
  }

  /**
   * 종료된 집중 세션에 집중 회고를 작성한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @param requestBody 집중 회고 작성 요청 본문
   * @param request HTTP 요청
   * @return 생성된 기록 ID와 요청 메타데이터
   * @throws BusinessException 요청 본문이 없거나 입력값·권한·상태 검증에 실패한 경우
   */
  @Override
  @PostMapping("/{sessionId}/reflection")
  public CommonResponse<FocusReflectionCreateResponse> createFocusReflection(
      @AuthenticationPrincipal String userId,
      @PathVariable("sessionId") String sessionId,
      @Valid @RequestBody(required = false) FocusReflectionCreateRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    FocusReflectionCreateResult result =
        retrospectiveFacade.createReflection(requestBody.toCommand(userId, sessionId));
    LOG.debug("집중 회고 작성 완료");
    return CommonResponse.success(
        FocusReflectionCreateResponse.from(result), request.getRequestId());
  }

  /**
   * 인증된 사용자가 작성한 집중 회고를 수정한다.
   *
   * @param userId 인증된 사용자 ID
   * @param recordId 수정할 집중 기록 ID
   * @param requestBody 집중 회고 수정 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   * @throws BusinessException 요청 본문이 없거나 입력값·권한·상태 검증에 실패한 경우
   */
  @Override
  @PatchMapping("/{recordId}/reflection")
  public CommonResponse<Void> updateFocusReflection(
      @AuthenticationPrincipal String userId,
      @PathVariable("recordId") Long recordId,
      @Valid @RequestBody(required = false) FocusReflectionUpdateRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    retrospectiveFacade.updateReflection(requestBody.toCommand(userId, recordId));
    LOG.debug("집중 회고 수정 완료");
    return CommonResponse.successWithoutData(request.getRequestId());
  }

  /**
   * 인증된 사용자가 작성한 집중 회고 상세 정보를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param recordId 조회할 집중 기록 ID
   * @param request HTTP 요청
   * @return 집중 회고 상세 조회 응답
   * @throws BusinessException recordId가 유효하지 않거나 회고가 없거나 조회 권한이 없는 경우
   */
  @Override
  @GetMapping("/{recordId}")
  public CommonResponse<FocusReflectionDetailResponse> getFocusReflectionDetail(
      @AuthenticationPrincipal String userId,
      @PathVariable("recordId") Long recordId,
      HttpServletRequest request) {
    FocusReflectionDetailResponse response =
        FocusReflectionDetailResponse.from(
            retrospectiveFacade.getReflectionDetail(userId, recordId));
    LOG.debug("집중 회고 상세 조회 완료");
    return CommonResponse.success(response, request.getRequestId());
  }

  /**
   * 집중 회고 상세 조회 요청에서 recordId 경로 변수 타입 변환 실패 시 INVALID_RECORD_ID 오류 응답을 반환한다.
   *
   * @param exception 경로 변수 타입 불일치 예외
   * @param request HTTP 요청
   * @return 오류 응답
   */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ErrorResponse> handleRecordIdTypeMismatch(
      MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
    if ("GET".equalsIgnoreCase(request.getMethod()) && "recordId".equals(exception.getName())) {
      LOG.debug("집중 회고 상세 조회 recordId 경로 변수 타입 불일치");
      return ResponseEntity.status(FocusRecordErrorCode.INVALID_RECORD_ID.httpStatus())
          .body(ErrorResponse.from(FocusRecordErrorCode.INVALID_RECORD_ID, request.getRequestId()));
    }
    LOG.debug("집중 회고 요청 경로 변수 타입 불일치");
    return ResponseEntity.status(CommonErrorCode.INVALID_REQUEST.httpStatus())
        .body(ErrorResponse.from(CommonErrorCode.INVALID_REQUEST, request.getRequestId()));
  }
}
