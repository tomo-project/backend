package com.tomo.todo.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tomo.common.auth.config.SecurityConfig;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.todo.service.TodoFacade;
import com.tomo.todo.service.model.TodoCalendarItemResult;
import com.tomo.todo.service.query.TodoCalendarQuery;
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(CalendarController.class)
@Import({SecurityConfig.class, CalendarControllerTest.JwtTestConfig.class})
@ActiveProfiles("test")
class CalendarControllerTest {
  private static final String PATH = "/api/v1/calendar";
  private static final String USER_ID = "user-id";
  private static final long SESSION_ID = 10L;
  private static final Instant NOW = Instant.parse("2026-11-30T00:00:00Z");

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenProvider accessTokenProvider;

  @MockitoBean private LoginSessionService loginSessionService;
  @MockitoBean private TodoFacade todoFacade;

  @Test
  @DisplayName("유효한 JWT와 startDate·endDate로 캘린더 조회 요청하면 200과 data.todo 배열 응답을 반환한다")
  void getsCalendarTodos() throws Exception {
    // given
    String token = accessToken();
    TodoCalendarQuery expectedQuery =
        new TodoCalendarQuery(USER_ID, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getCalendarTodos(expectedQuery))
        .thenReturn(
            List.of(new TodoCalendarItemResult(1L, LocalDate.of(2026, 10, 6), "공부공부", true)));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("startDate", "2026-10-01")
                .param("endDate", "2026-10-31"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(1))
        .andExpect(jsonPath("$.data.todo[0].date").value("2026-10-06"))
        .andExpect(jsonPath("$.data.todo[0].title").value("공부공부"))
        .andExpect(jsonPath("$.data.todo[0].isCompleted").value(true))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    verify(todoFacade).getCalendarTodos(expectedQuery);
  }

  @Test
  @DisplayName("캘린더 조회 시 날짜 형식이 올바르지 않으면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidDateFormatWhenGettingCalendar() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("startDate", "2026-10-XX")
                .param("endDate", "2026-10-31"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("캘린더 조회 시 startDate가 누락되면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingStartDate() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("endDate", "2026-10-31"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("캘린더 조회 시 endDate가 누락되면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingEndDate() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("startDate", "2026-10-01"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    verifyNoInteractions(todoFacade);
  }

  @Test
  @DisplayName("캘린더 조회 시 startDate가 endDate보다 늦으면 400 INVALID_REQUEST를 반환한다")
  void rejectsReversedCalendarRange() throws Exception {
    // given
    String token = accessToken();
    TodoCalendarQuery invalidQuery =
        new TodoCalendarQuery(USER_ID, LocalDate.of(2026, 10, 31), LocalDate.of(2026, 10, 1));
    when(loginSessionService.isValidAccessSession(USER_ID, SESSION_ID)).thenReturn(true);
    when(todoFacade.getCalendarTodos(invalidQuery))
        .thenThrow(new BusinessException(CommonErrorCode.INVALID_REQUEST));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("startDate", "2026-10-31")
                .param("endDate", "2026-10-01"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
  }

  @Test
  @DisplayName("캘린더 조회 시 Access Token이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsMissingToken() throws Exception {
    // when
    ResultActions result =
        mockMvc.perform(get(PATH).param("startDate", "2026-10-01").param("endDate", "2026-10-31"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));

    verifyNoInteractions(todoFacade);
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
