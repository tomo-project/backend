package com.tomo.todo.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.todo.service.model.TodoFocusAccess;

/** 집중 세션에서 사용하는 To-do 접근 검증 계약. */
public interface TodoFocusQueryService {
  /**
   * 집중 세션에 연결할 To-do의 존재와 소유권을 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 연결할 To-do ID
   * @return 존재하는 To-do의 접근 결과
   * @throws BusinessException To-do가 존재하지 않는 경우
   */
  TodoFocusAccess getTodoFocusAccess(String userId, Long todoId);
}
