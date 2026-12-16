package com.tomo.todo.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tomo.common.auth.config.SecurityConfig;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.common.exception.BusinessException;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.exception.TodoErrorCode;
import com.tomo.todo.service.TodoFacade;
import com.tomo.todo.service.command.CreateTodoCommand;
import com.tomo.todo.service.command.UpdateTodoCommand;
import com.tomo.todo.service.command.UpdateTodoCompletionCommand;
import com.tomo.todo.service.model.TodoDetailResult;
import com.tomo.todo.service.model.TodoListItemResult;
import com.tomo.todo.service.model.TodoListResult;
import com.tomo.todo.service.model.TodoListSort;
import com.tomo.todo.service.model.TodoListStatus;
import com.tomo.todo.service.model.TodoReminderFilter;
import com.tomo.todo.service.query.TodoListQuery;
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(TodoController.class)
@Import({SecurityConfig.class, TodoControllerTest.JwtTestConfig.class})
@ActiveProfiles("test")
class TodoControllerTest {
  private static final String PATH = "/api/v1/todos";
  private static final String USER_ID = "user-id";
  private static final long SESSION_ID = 10L;
  private static final Instant NOW = Instant.parse("2026-11-30T00:00:00Z");

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenProvider accessTokenProvider;

  @MockitoBean private LoginSessionService loginSessionService;
  @MockitoBean private TodoFacade todoFacade;

  @Test
  @DisplayName("유효한 JWT와 필수 정보·알림 시각으로 요청하면 200과 data 없는 성공 응답을 반환한다")
  void createsTodoWithReminder() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "title": "자료구조 2장 학습",
                                                  "name": "전공",
                                                  "priority": "HIGH",
                                                  "dueDate": "2026-10-06",
                                                  "estimatedMinutes": 60,
                                                  "reminderAt": "2026-10-06T18:00:00+09:00"
                                                }
                                                """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade)
        .createTodo(
            new CreateTodoCommand(
                USER_ID,
                "자료구조 2장 학습",
                "전공",
                TodoPriority.HIGH,
                LocalDate.of(2026, 10, 6),
                60,
                OffsetDateTime.parse("2026-10-06T18:00:00+09:00")
                    .withOffsetSameInstant(ZoneOffset.UTC)));
  }

  @Test
  @DisplayName("선택 항목인 알림 시각이 없어도 200과 data 없는 성공 응답을 반환한다")
  void createsTodoWithoutReminder() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "title": "자료구조 2장 학습",
                                                  "name": "전공",
                                                  "priority": "HIGH",
                                                  "dueDate": "2026-10-06",
                                                  "estimatedMinutes": 60
                                                }
                                                """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    verify(todoFacade)
        .createTodo(
            new CreateTodoCommand(
                USER_ID,
                "자료구조 2장 학습",
                "전공",
                TodoPriority.HIGH,
                LocalDate.of(2026, 10, 6),
                60,
                null));
  }

  @Test
  @DisplayName("To-do 생성 요청 본문이 없으면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingCreateRequestBody() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("필드 형식이 잘못되었거나 도메인 검증에 실패하면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidCreateRequest() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "title": "  ",
                                                  "name": "전공",
                                                  "priority": "HIGH",
                                                  "dueDate": "2026-10-06",
                                                  "estimatedMinutes": 60
                                                }
                                                """));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("To-do 생성 시 estimatedMinutes에 소수·문자열·int32 초과 값을 전달하면 400 INVALID_REQUEST를 반환한다")
  void rejectsNonIntegerEstimatedMinutesOnCreate() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    List<String> invalidValues = List.of("1.5", "1.0", "\"60\"", "2147483648");

    // when
    for (String invalidValue : invalidValues) {
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"title\":\"자료구조 2장 학습\",\"name\":\"전공\",\"priority\":\"HIGH\","
                          + "\"dueDate\":\"2026-10-06\",\"estimatedMinutes\":"
                          + invalidValue
                          + "}"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("To-do 수정 시 estimatedMinutes에 소수·문자열·int32 초과 값을 전달하면 400 INVALID_REQUEST를 반환한다")
  void rejectsNonIntegerEstimatedMinutesOnUpdate() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    List<String> invalidValues = List.of("1.5", "1.0", "\"60\"", "2147483648");

    // when
    for (String invalidValue : invalidValues) {
      mockMvc
          .perform(
              patch(PATH + "/{todoId}", 1L)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"estimatedMinutes\":" + invalidValue + "}"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("Access Token이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsMissingToken() throws Exception {
    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "title": "자료구조 2장 학습",
                                                  "name": "전공",
                                                  "priority": "HIGH",
                                                  "dueDate": "2026-10-06",
                                                  "estimatedMinutes": 60
                                                }
                                                """));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("생성 권한이 없으면 403 TODO_CREATE_FORBIDDEN을 반환한다")
  void returnsTodoCreateForbidden() throws Exception {
    // given
    String token = accessToken();
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "자료구조 2장 학습", "전공", TodoPriority.HIGH, LocalDate.of(2026, 10, 6), 60, null);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_CREATE_FORBIDDEN))
        .when(todoFacade)
        .createTodo(command);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "title": "자료구조 2장 학습",
                                                  "name": "전공",
                                                  "priority": "HIGH",
                                                  "dueDate": "2026-10-06",
                                                  "estimatedMinutes": 60
                                                }
                                                """));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("TODO_CREATE_FORBIDDEN"));
  }

  @Test
  @DisplayName("유효한 JWT와 조회 조건으로 목록 조회 요청하면 200과 data.todo 페이지 응답을 반환한다")
  void getsTodoList() throws Exception {
    // given
    String token = accessToken();
    TodoListQuery expectedQuery =
        new TodoListQuery(
            USER_ID,
            LocalDate.of(2026, 10, 6),
            TodoListStatus.TODAY,
            TodoListSort.ESTIMATED_MINUTES,
            TodoReminderFilter.REMINDER,
            0,
            20);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getTodoList(expectedQuery))
        .thenReturn(
            new TodoListResult(
                List.of(
                    new TodoListItemResult(
                        1L,
                        "자료구조 2장 학습",
                        "전공",
                        TodoPriority.HIGH,
                        LocalDate.of(2026, 10, 6),
                        60,
                        false,
                        OffsetDateTime.of(2026, 10, 6, 9, 0, 0, 0, ZoneOffset.UTC))),
                0,
                20,
                1L));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("date", "2026-10-06")
                .param("status", "TODAY")
                .param("sort", "ESTIMATED_MINUTES")
                .param("filter", "REMINDER")
                .param("page", "0")
                .param("size", "20"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(1))
        .andExpect(jsonPath("$.data.todo[0].title").value("자료구조 2장 학습"))
        .andExpect(jsonPath("$.data.todo[0].name").value("전공"))
        .andExpect(jsonPath("$.data.todo[0].priority").value("HIGH"))
        .andExpect(jsonPath("$.data.todo[0].dueDate").value("2026-10-06"))
        .andExpect(jsonPath("$.data.todo[0].estimatedMinutes").value(60))
        .andExpect(jsonPath("$.data.todo[0].completed").value(false))
        .andExpect(jsonPath("$.data.todo[0].reminderAt").value("2026-10-06T09:00:00Z"))
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20))
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade).getTodoList(expectedQuery);
  }

  @Test
  @DisplayName("To-do 목록 조회 시 잘못된 쿼리 파라미터 형식이 전달되면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidQueryParamWhenGettingList() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("status", "INVALID_STATUS"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("유효한 JWT와 todoId로 상세 조회 요청하면 200과 To-do 상세 데이터를 반환한다")
  void getsTodoDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getTodoDetail(USER_ID, 1L))
        .thenReturn(
            new TodoDetailResult(
                "자료구조 2장 학습",
                "전공",
                TodoPriority.HIGH,
                60,
                LocalDate.of(2026, 10, 6),
                OffsetDateTime.of(2026, 10, 6, 9, 0, 0, 0, ZoneOffset.UTC),
                false));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.title").value("자료구조 2장 학습"))
        .andExpect(jsonPath("$.data.name").value("전공"))
        .andExpect(jsonPath("$.data.priority").value("HIGH"))
        .andExpect(jsonPath("$.data.estimatedMinutes").value(60))
        .andExpect(jsonPath("$.data.dueDate").value("2026-10-06"))
        .andExpect(jsonPath("$.data.reminderAt").value("2026-10-06T09:00:00Z"))
        .andExpect(jsonPath("$.data.completed").value(false))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade).getTodoDetail(USER_ID, 1L);
  }

  @Test
  @DisplayName("To-do 상세 조회 시 todoId가 숫자가 아니면 400 INVALID_TODO_ID를 반환한다")
  void rejectsNonNumericTodoIdWhenGettingDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/abc").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_TODO_ID"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("To-do 상세 조회 시 todoId가 0 이하이면 400 INVALID_TODO_ID를 반환한다")
  void rejectsNonPositiveTodoIdWhenGettingDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getTodoDetail(USER_ID, 0L))
        .thenThrow(new BusinessException(TodoErrorCode.INVALID_TODO_ID));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/0").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_TODO_ID"));
  }

  @Test
  @DisplayName("다른 사용자의 To-do를 상세 조회하면 403 TODO_VIEW_FORBIDDEN을 반환한다")
  void returnsTodoViewForbiddenWhenGettingDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getTodoDetail(USER_ID, 1L))
        .thenThrow(new BusinessException(TodoErrorCode.TODO_VIEW_FORBIDDEN));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("TODO_VIEW_FORBIDDEN"));
  }

  @Test
  @DisplayName("존재하지 않는 To-do를 상세 조회하면 404 TODO_NOT_FOUND를 반환한다")
  void returnsTodoNotFoundWhenGettingDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getTodoDetail(USER_ID, 1L))
        .thenThrow(new BusinessException(TodoErrorCode.TODO_NOT_FOUND));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));
  }

  @Test
  @DisplayName("유효한 JWT와 수정 정보로 요청하면 200과 data 없는 성공 응답을 반환한다")
  void updatesTodo() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "title": "자료구조 3장 학습",
                                                  "name": "전공",
                                                  "priority": "MEDIUM",
                                                  "dueDate": "2026-10-07",
                                                  "estimatedMinutes": 90,
                                                  "reminderAt": "2026-10-07T18:00:00+09:00"
                                                }
                                                """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade)
        .updateTodo(
            new UpdateTodoCommand(
                USER_ID,
                1L,
                "자료구조 3장 학습",
                "전공",
                TodoPriority.MEDIUM,
                LocalDate.of(2026, 10, 7),
                90,
                OffsetDateTime.parse("2026-10-07T18:00:00+09:00")
                    .withOffsetSameInstant(ZoneOffset.UTC)));
  }

  @Test
  @DisplayName("수정 요청에 reminderAt null을 명시하면 기존 알림을 해제하도록 전달한다")
  void clearsReminderWhenExplicitlyNull() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reminderAt\":null}"));

    // then
    result.andExpect(status().isOk());
    verify(todoFacade)
        .updateTodo(
            new UpdateTodoCommand(
                USER_ID,
                1L,
                null,
                null,
                null,
                null,
                null,
                null,
                Set.of(UpdateTodoCommand.Field.REMINDER_AT)));
  }

  @Test
  @DisplayName("To-do 수정 요청 본문이 없으면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingUpdateRequestBody() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("To-do 수정 시 예상 학습시간이 0 이하이면 @Valid 검증으로 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidEstimatedMinutesWhenUpdating() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estimatedMinutes\":0}"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("다른 사용자의 To-do를 수정하면 403 TODO_UPDATE_FORBIDDEN을 반환한다")
  void returnsTodoUpdateForbidden() throws Exception {
    // given
    String token = accessToken();
    UpdateTodoCommand command =
        new UpdateTodoCommand(USER_ID, 1L, "자료구조 3장 학습", null, null, null, null, null);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_UPDATE_FORBIDDEN))
        .when(todoFacade)
        .updateTodo(command);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"자료구조 3장 학습\"}"));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("TODO_UPDATE_FORBIDDEN"));
  }

  @Test
  @DisplayName("존재하지 않는 To-do를 수정하면 404 TODO_NOT_FOUND를 반환한다")
  void returnsTodoNotFoundWhenUpdating() throws Exception {
    // given
    String token = accessToken();
    UpdateTodoCommand command =
        new UpdateTodoCommand(USER_ID, 1L, "자료구조 3장 학습", null, null, null, null, null);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_NOT_FOUND))
        .when(todoFacade)
        .updateTodo(command);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"자료구조 3장 학습\"}"));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));
  }

  @Test
  @DisplayName("동시 수정 충돌이 발생하면 409 TODO_UPDATE_CONFLICT를 반환한다")
  void returnsTodoUpdateConflict() throws Exception {
    // given
    String token = accessToken();
    UpdateTodoCommand command =
        new UpdateTodoCommand(USER_ID, 1L, "자료구조 3장 학습", null, null, null, null, null);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_UPDATE_CONFLICT))
        .when(todoFacade)
        .updateTodo(command);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"자료구조 3장 학습\"}"));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("TODO_UPDATE_CONFLICT"));
  }

  @Test
  @DisplayName("유효한 JWT와 todoId로 삭제 요청하면 200과 data 없는 성공 응답을 반환한다")
  void deletesTodo() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(delete(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade).deleteTodo(USER_ID, 1L);
  }

  @Test
  @DisplayName("To-do 삭제 시 todoId가 숫자가 아니면 400 INVALID_TODO_ID를 반환한다")
  void rejectsNonNumericTodoIdWhenDeleting() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(delete(PATH + "/abc").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_TODO_ID"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("To-do 삭제 시 todoId가 0 이하이면 400 INVALID_TODO_ID를 반환한다")
  void rejectsNonPositiveTodoIdWhenDeleting() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.INVALID_TODO_ID))
        .when(todoFacade)
        .deleteTodo(USER_ID, 0L);

    // when
    ResultActions result =
        mockMvc.perform(delete(PATH + "/0").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_TODO_ID"));
  }

  @Test
  @DisplayName("다른 사용자의 To-do를 삭제하면 403 TODO_DELETE_FORBIDDEN을 반환한다")
  void returnsTodoDeleteForbidden() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_DELETE_FORBIDDEN))
        .when(todoFacade)
        .deleteTodo(USER_ID, 1L);

    // when
    ResultActions result =
        mockMvc.perform(delete(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("TODO_DELETE_FORBIDDEN"));
  }

  @Test
  @DisplayName("존재하지 않는 To-do를 삭제하면 404 TODO_NOT_FOUND를 반환한다")
  void returnsTodoNotFoundWhenDeleting() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_NOT_FOUND))
        .when(todoFacade)
        .deleteTodo(USER_ID, 1L);

    // when
    ResultActions result =
        mockMvc.perform(delete(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));
  }

  @Test
  @DisplayName("동시 삭제 충돌이 발생하면 409 TODO_DELETE_CONFLICT를 반환한다")
  void returnsTodoDeleteConflict() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_DELETE_CONFLICT))
        .when(todoFacade)
        .deleteTodo(USER_ID, 1L);

    // when
    ResultActions result =
        mockMvc.perform(delete(PATH + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("TODO_DELETE_CONFLICT"));
  }

  @Test
  @DisplayName("유효한 JWT와 isCompleted로 완료 상태 변경 요청하면 200과 data 없는 성공 응답을 반환한다")
  void updatesTodoCompletion() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"isCompleted\":true}"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade).updateTodoCompletion(new UpdateTodoCompletionCommand(USER_ID, 1L, true));
  }

  @Test
  @DisplayName("To-do 완료 상태 변경 시 요청 본문이나 isCompleted 필드가 없으면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingOrNullCompletionRequest() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions missingBodyResult =
        mockMvc.perform(
            patch(PATH + "/1/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON));
    ResultActions nullFieldResult =
        mockMvc.perform(
            patch(PATH + "/1/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"));

    // then
    missingBodyResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    nullFieldResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("To-do 완료 상태 변경 시 todoId가 숫자가 아니면 400 INVALID_REQUEST를 반환한다")
  void rejectsNonNumericTodoIdWhenUpdatingCompletion() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/abc/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"isCompleted\":true}"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("다른 사용자의 To-do 완료 상태를 변경하면 403 TODO_COMPLETION_FORBIDDEN을 반환한다")
  void returnsTodoCompletionForbidden() throws Exception {
    // given
    String token = accessToken();
    UpdateTodoCompletionCommand command = new UpdateTodoCompletionCommand(USER_ID, 1L, true);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_COMPLETION_FORBIDDEN))
        .when(todoFacade)
        .updateTodoCompletion(command);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"isCompleted\":true}"));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("TODO_COMPLETION_FORBIDDEN"));
  }

  @Test
  @DisplayName("존재하지 않는 To-do 완료 상태를 변경하면 404 TODO_NOT_FOUND를 반환한다")
  void returnsTodoNotFoundWhenUpdatingCompletion() throws Exception {
    // given
    String token = accessToken();
    UpdateTodoCompletionCommand command = new UpdateTodoCompletionCommand(USER_ID, 1L, true);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_NOT_FOUND))
        .when(todoFacade)
        .updateTodoCompletion(command);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"isCompleted\":true}"));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));
  }

  @Test
  @DisplayName("현재 상태와 동일한 완료 상태를 요청하면 409 TODO_STATE_CONFLICT를 반환한다")
  void returnsTodoStateConflictWhenUpdatingCompletion() throws Exception {
    // given
    String token = accessToken();
    UpdateTodoCompletionCommand command = new UpdateTodoCompletionCommand(USER_ID, 1L, true);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.TODO_STATE_CONFLICT))
        .when(todoFacade)
        .updateTodoCompletion(command);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/1/completion")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"isCompleted\":true}"));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("TODO_STATE_CONFLICT"));
  }

  private String accessToken() {
    return accessTokenProvider.issue(USER_ID, SESSION_ID, NOW.plusSeconds(600));
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class JwtTestConfig {
    @Bean
    AccessTokenProvider accessTokenProvider() {
      return new AccessTokenProvider(
          Jwts.SIG.HS256.key().build(), Clock.fixed(NOW, ZoneOffset.UTC));
    }
  }
}
