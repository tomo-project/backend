package com.tomo.focus.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.focus.service.model.FocusSessionReflectionAccess;

/** 집중 회고에서 사용하는 집중 세션 접근·종료 상태 검증 계약. */
public interface FocusReflectionSessionQueryService {
  /**
   * 회고를 작성할 집중 세션의 존재, 소유권 및 종료 상태를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @return 존재하는 집중 세션의 회고 작성 가능 여부
   * @throws BusinessException 인증 정보가 없거나, sessionId가 비어 있거나, 집중 세션이 존재하지 않거나, 본인 세션이 아직 종료되지 않은 경우
   */
  FocusSessionReflectionAccess getSessionForReflection(String userId, String sessionId);

  /**
   * 지정한 집중 세션이 인증된 사용자 소유인지 확인한다.
   *
   * @param userId 인증된 사용자 ID
   * @param sessionId 집중 세션 ID
   * @return 세션이 존재하고 요청한 사용자 소유이면 true, 그렇지 않으면 false
   * @throws BusinessException 인증 정보가 없거나 sessionId가 비어 있는 경우
   */
  boolean isSessionOwner(String userId, String sessionId);
}
