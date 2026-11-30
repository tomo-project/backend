package com.tomo.todo.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.service.model.TodoDetailResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** To-do를 조회한다. */
@Service
public class TodoQueryService {
  private final TodoAccessService todoAccessService;

  /**
   * To-do 소유권 및 존재 검증 서비스를 주입받는다.
   *
   * @param todoAccessService To-do 소유권 및 존재 검증 서비스
   */
  public TodoQueryService(TodoAccessService todoAccessService) {
    this.todoAccessService = todoAccessService;
  }

  /**
   * 인증된 사용자 소유의 삭제되지 않은 To-do 상세 정보를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 조회할 To-do ID
   * @return To-do 상세 조회 결과
   * @throws BusinessException todoId가 유효하지 않거나, 대상이 존재하지 않거나, 조회 권한이 없는 경우
   */
  @Transactional(readOnly = true)
  public TodoDetailResult getTodoDetail(String userId, Long todoId) {
    Todo todo = todoAccessService.getOwnedTodo(userId, todoId);
    return TodoDetailResult.from(todo);
  }
}
