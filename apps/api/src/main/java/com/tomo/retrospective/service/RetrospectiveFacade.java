package com.tomo.retrospective.service;

import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.service.FocusReflectionSessionQueryService;
import com.tomo.focus.service.model.FocusSessionReflectionAccess;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.service.command.CreateFocusReflectionCommand;
import com.tomo.retrospective.service.command.UpdateFocusReflectionCommand;
import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import com.tomo.retrospective.service.model.FocusReflectionUpdateTarget;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 집중 회고 작성·수정과 집중 세션 접근·상태 검증을 조정한다. */
@Service
public class RetrospectiveFacade {
  private final RetrospectiveCommandService retrospectiveCommandService;
  private final FocusReflectionSessionQueryService focusReflectionSessionQueryService;

  /**
   * 집중 회고 명령 서비스와 집중 세션 검증 계약을 주입받는다.
   *
   * @param retrospectiveCommandService 집중 회고 명령 서비스
   * @param focusReflectionSessionQueryService 집중 세션 회고 접근 검증 계약
   */
  public RetrospectiveFacade(
      RetrospectiveCommandService retrospectiveCommandService,
      FocusReflectionSessionQueryService focusReflectionSessionQueryService) {
    this.retrospectiveCommandService = retrospectiveCommandService;
    this.focusReflectionSessionQueryService = focusReflectionSessionQueryService;
  }

  /**
   * 인증된 사용자의 종료된 집중 세션에 집중 회고를 작성한다.
   *
   * @param command 집중 회고 작성 입력 값
   * @return 생성된 집중 회고 ID
   * @throws BusinessException 인증 정보, 입력값, 세션 존재·소유권·종료 상태 또는 중복 회고 검증에 실패한 경우
   */
  @Transactional
  public FocusReflectionCreateResult createReflection(CreateFocusReflectionCommand command) {
    if (command == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    if (command.userId() == null || command.userId().isBlank()) {
      throw new BusinessException(AuthErrorCode.INVALID_ACCESS_TOKEN);
    }
    RetrospectiveCommandService.validateCreateCommand(command);

    FocusSessionReflectionAccess access =
        focusReflectionSessionQueryService.getSessionForReflection(
            command.userId(), command.sessionId());
    if (access == FocusSessionReflectionAccess.FORBIDDEN) {
      throw new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_CREATE_FORBIDDEN);
    }

    return retrospectiveCommandService.createReflection(command);
  }

  /**
   * 인증된 사용자가 작성한 집중 회고를 수정한다.
   *
   * @param command 집중 회고 수정 입력 값
   * @throws BusinessException 인증 정보, 입력값, 회고 존재, 수정 권한 또는 동시 수정 충돌 검증에 실패한 경우
   */
  @Transactional
  public void updateReflection(UpdateFocusReflectionCommand command) {
    if (command == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
    if (command.userId() == null || command.userId().isBlank()) {
      throw new BusinessException(AuthErrorCode.INVALID_ACCESS_TOKEN);
    }
    RetrospectiveCommandService.validateUpdateCommand(command);

    FocusReflectionUpdateTarget target =
        retrospectiveCommandService.getReflectionForUpdate(command.recordId());
    if (!focusReflectionSessionQueryService.isSessionOwner(command.userId(), target.sessionId())) {
      throw new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_FORBIDDEN);
    }

    retrospectiveCommandService.updateReflection(command, target);
  }
}
