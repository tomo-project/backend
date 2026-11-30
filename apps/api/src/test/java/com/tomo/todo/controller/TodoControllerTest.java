package com.tomo.todo.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
                      "category": "전공",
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
                      "category": "전공",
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
                      "category": "전공",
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
                      "category": "전공",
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
                      "category": "전공",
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
  @DisplayName("동시 요청 충돌이 발생하면 409 CONCURRENT_REQUEST_CONFLICT를 반환한다")
  void returnsConcurrentRequestConflict() throws Exception {
    // given
    String token = accessToken();
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "자료구조 2장 학습", "전공", TodoPriority.HIGH, LocalDate.of(2026, 10, 6), 60, null);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(TodoErrorCode.CONCURRENT_REQUEST_CONFLICT))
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
                      "category": "전공",
                      "priority": "HIGH",
                      "dueDate": "2026-10-06",
                      "estimatedMinutes": 60
                    }
                    """));

    // then
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("CONCURRENT_REQUEST_CONFLICT"));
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
                      "category": "전공",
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
