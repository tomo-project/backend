package com.tomo.todo.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tomo.common.auth.config.SecurityConfig;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.exception.TodoErrorCode;
import com.tomo.todo.service.TodoFacade;
import com.tomo.todo.service.command.CreateTodoCommand;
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
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "  ", "전공", TodoPriority.HIGH, LocalDate.of(2026, 10, 6), 60, null);
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(CommonErrorCode.INVALID_REQUEST))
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
