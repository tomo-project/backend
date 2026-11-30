package com.tomo.todo.controller;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.response.CommonResponse;
import com.tomo.todo.controller.docs.CalendarApiDocs;
import com.tomo.todo.dto.response.TodoCalendarResponse;
import com.tomo.todo.service.TodoFacade;
import com.tomo.todo.service.query.TodoCalendarQuery;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 캘린더 조회 기능을 처리한다. */
@RestController
@RequestMapping("/api/v1/calendar")
public class CalendarController implements CalendarApiDocs {
  private static final Logger LOG = LoggerFactory.getLogger(CalendarController.class);

  private final TodoFacade todoFacade;

  /**
   * To-do Facade를 주입받는다.
   *
   * @param todoFacade To-do 업무 조정 객체
   */
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "Spring이 관리하는 Facade 빈을 공유 의존성으로 주입받는다.")
  public CalendarController(TodoFacade todoFacade) {
    this.todoFacade = todoFacade;
  }

  /**
   * 현재 인증된 사용자의 캘린더 To-do 목록을 조회 기간에 따라 조회한다.
   *
   * @param userId 인증된 사용자 ID
   * @param startDate 조회 시작일
   * @param endDate 조회 종료일
   * @param request HTTP 요청
   * @return 캘린더 조회 응답
   * @throws BusinessException 조회 시작일·종료일이 누락되었거나 기간이 유효하지 않은 경우
   */
  @Override
  @GetMapping
  public CommonResponse<TodoCalendarResponse> getCalendarTodos(
      @AuthenticationPrincipal String userId,
      @RequestParam(value = "startDate") LocalDate startDate,
      @RequestParam(value = "endDate") LocalDate endDate,
      HttpServletRequest request) {
    TodoCalendarQuery query = new TodoCalendarQuery(userId, startDate, endDate);
    TodoCalendarResponse response = TodoCalendarResponse.from(todoFacade.getCalendarTodos(query));

    LOG.debug("캘린더 조회 완료");

    return CommonResponse.success(response, request.getRequestId());
  }
}
