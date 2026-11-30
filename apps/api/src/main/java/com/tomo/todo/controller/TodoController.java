package com.tomo.todo.controller;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.common.response.CommonResponse;
import com.tomo.common.response.ErrorResponse;
import com.tomo.todo.controller.docs.TodoApiDocs;
import com.tomo.todo.dto.request.TodoCompletionUpdateRequest;
import com.tomo.todo.dto.request.TodoCreateRequest;
import com.tomo.todo.dto.request.TodoUpdateRequest;
import com.tomo.todo.dto.response.TodoDetailResponse;
import com.tomo.todo.dto.response.TodoListResponse;
import com.tomo.todo.exception.TodoErrorCode;
import com.tomo.todo.service.TodoFacade;
import com.tomo.todo.service.model.TodoListSort;
import com.tomo.todo.service.model.TodoListStatus;
import com.tomo.todo.service.model.TodoReminderFilter;
import com.tomo.todo.service.query.TodoListQuery;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** To-do 기능을 처리한다. */
@RestController
@RequestMapping("/api/v1/todos")
public class TodoController implements TodoApiDocs {
  private static final Logger LOG = LoggerFactory.getLogger(TodoController.class);

  private final TodoFacade todoFacade;

  /**
   * To-do Facade를 주입받는다.
   *
   * @param todoFacade To-do 업무 조정 객체
   */
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "Spring이 관리하는 Facade 빈을 공유 의존성으로 주입받는다.")
  public TodoController(TodoFacade todoFacade) {
    this.todoFacade = todoFacade;
  }

  /**
   * 현재 인증된 사용자의 To-do를 생성한다.
   *
   * @param userId 인증된 사용자 ID
   * @param requestBody To-do 생성 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   * @throws BusinessException 요청 본문이나 필드가 유효하지 않거나 생성할 수 없는 경우
   */
  @Override
  @PostMapping
  public CommonResponse<Void> createTodo(
      @AuthenticationPrincipal String userId,
      @Valid @RequestBody(required = false) TodoCreateRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }

    todoFacade.createTodo(requestBody.toCommand(userId));

    LOG.debug("To-do 생성 완료");

    return CommonResponse.successWithoutData(request.getRequestId());
  }

  /**
   * 현재 인증된 사용자의 To-do 목록을 조건·정렬·페이지네이션에 따라 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param date 조회 날짜
   * @param status 상태 필터 (TODAY, EXPECTED)
   * @param sort 정렬 기준 (ESTIMATED_MINUTES, PRIORITY)
   * @param filter 알림 설정 여부 필터 (REMINDER, NO_REMINDER)
   * @param page 페이지 번호(0부터 시작)
   * @param size 페이지 크기
   * @param request HTTP 요청
   * @return To-do 목록 조회 응답
   */
  @Override
  @GetMapping
  public CommonResponse<TodoListResponse> getTodoList(
      @AuthenticationPrincipal String userId,
      @RequestParam(value = "date", required = false) LocalDate date,
      @RequestParam(value = "status", required = false) TodoListStatus status,
      @RequestParam(value = "sort", required = false) TodoListSort sort,
      @RequestParam(value = "filter", required = false) TodoReminderFilter filter,
      @RequestParam(value = "page", required = false) Integer page,
      @RequestParam(value = "size", required = false) Integer size,
      HttpServletRequest request) {
    TodoListQuery query = new TodoListQuery(userId, date, status, sort, filter, page, size);
    TodoListResponse response = TodoListResponse.from(todoFacade.getTodoList(query));

    LOG.debug("To-do 목록 조회 완료");

    return CommonResponse.success(response, request.getRequestId());
  }

  /**
   * 현재 인증된 사용자의 To-do 상세 정보를 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 조회할 To-do ID
   * @param request HTTP 요청
   * @return To-do 상세 조회 응답
   * @throws BusinessException todoId가 유효하지 않거나 조회할 수 없는 경우
   */
  @Override
  @GetMapping("/{todoId}")
  public CommonResponse<TodoDetailResponse> getTodoDetail(
      @AuthenticationPrincipal String userId,
      @PathVariable("todoId") Long todoId,
      HttpServletRequest request) {
    TodoDetailResponse response = TodoDetailResponse.from(todoFacade.getTodoDetail(userId, todoId));

    LOG.debug("To-do 상세 조회 완료");

    return CommonResponse.success(response, request.getRequestId());
  }

  /**
   * 현재 인증된 사용자의 To-do를 수정한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 수정할 To-do ID
   * @param requestBody To-do 수정 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   * @throws BusinessException 요청 본문이나 필드가 유효하지 않거나 수정할 수 없는 경우
   */
  @Override
  @PatchMapping("/{todoId}")
  public CommonResponse<Void> updateTodo(
      @AuthenticationPrincipal String userId,
      @PathVariable("todoId") Long todoId,
      @Valid @RequestBody(required = false) TodoUpdateRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }

    todoFacade.updateTodo(requestBody.toCommand(userId, todoId));

    LOG.debug("To-do 수정 완료");

    return CommonResponse.successWithoutData(request.getRequestId());
  }

  /**
   * 현재 인증된 사용자의 To-do를 삭제한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 삭제할 To-do ID
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   * @throws BusinessException todoId가 유효하지 않거나 삭제할 수 없는 경우
   */
  @Override
  @DeleteMapping("/{todoId}")
  public CommonResponse<Void> deleteTodo(
      @AuthenticationPrincipal String userId,
      @PathVariable("todoId") Long todoId,
      HttpServletRequest request) {
    todoFacade.deleteTodo(userId, todoId);

    LOG.debug("To-do 삭제 완료");

    return CommonResponse.successWithoutData(request.getRequestId());
  }

  /**
   * 현재 인증된 사용자의 To-do 완료 상태를 변경한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 상태를 변경할 To-do ID
   * @param requestBody To-do 완료 상태 변경 요청 본문
   * @param request HTTP 요청
   * @return 데이터가 없는 성공 응답
   * @throws BusinessException 요청 본문이나 필드가 유효하지 않거나 상태를 변경할 수 없는 경우
   */
  @Override
  @PatchMapping("/{todoId}/completion")
  public CommonResponse<Void> updateTodoCompletion(
      @AuthenticationPrincipal String userId,
      @PathVariable("todoId") Long todoId,
      @Valid @RequestBody(required = false) TodoCompletionUpdateRequest requestBody,
      HttpServletRequest request) {
    if (requestBody == null) {
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }

    todoFacade.updateTodoCompletion(requestBody.toCommand(userId, todoId));

    LOG.debug("To-do 완료 상태 변경 완료");

    return CommonResponse.successWithoutData(request.getRequestId());
  }

  /**
   * To-do 상세 조회·삭제 요청에서 todoId 경로 변수 타입 변환 실패 시 INVALID_TODO_ID 오류 응답을 반환한다.
   *
   * @param exception 경로 변수 타입 불일치 예외
   * @param request HTTP 요청
   * @return 오류 응답
   */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ErrorResponse> handleTodoIdTypeMismatch(
      MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
    if (("GET".equalsIgnoreCase(request.getMethod())
            || "DELETE".equalsIgnoreCase(request.getMethod()))
        && "todoId".equals(exception.getName())) {
      LOG.debug("To-do 상세 조회 또는 삭제 ID 경로 변수 타입 불일치");
      return ResponseEntity.status(TodoErrorCode.INVALID_TODO_ID.httpStatus())
          .body(ErrorResponse.from(TodoErrorCode.INVALID_TODO_ID, request.getRequestId()));
    }
    LOG.debug("To-do 요청 파라미터 또는 경로 변수 타입 불일치");
    return ResponseEntity.status(CommonErrorCode.INVALID_REQUEST.httpStatus())
        .body(ErrorResponse.from(CommonErrorCode.INVALID_REQUEST, request.getRequestId()));
  }
}
