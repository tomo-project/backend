package com.tomo.todo.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.todo.service.model.TodoFocusAccess;
import com.tomo.todo.service.model.TodoFocusSummary;
import java.util.Collection;
import java.util.Map;

/** 집중 세션에서 사용하는 To-do 접근 검증 및 요약 조회 계약. */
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

  /**
   * 집중 세션 목록에 표시할 To-do 제목을 ID 목록으로 일괄 조회한다. 과거 학습 기록 표시를 위해 소프트 삭제된 To-do도 포함한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoIds 조회할 To-do ID 목록
   * @return To-do ID별 제목 맵
   */
  Map<Long, String> findTodoTitlesByIds(String userId, Collection<Long> todoIds);

  /**
   * 활성 집중 세션에 표시할 To-do 제목과 카테고리 이름을 단건 조회한다. 진행 중 연결 정보 유지를 위해 소프트 삭제된 To-do도 포함한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 조회할 To-do ID
   * @return To-do 요약 정보. 대상이 없거나 입력이 비어 있으면 null
   */
  TodoFocusSummary findTodoFocusSummary(String userId, Long todoId);
}
