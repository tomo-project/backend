package com.tomo.focus.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tomo.common.auth.config.SecurityConfig;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.focus.entity.FocusSessionAction;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.FocusFacade;
import com.tomo.focus.service.command.ChangeFocusSessionStatusCommand;
import com.tomo.focus.service.command.ExtendFocusSessionCommand;
import com.tomo.focus.service.command.LinkFocusSessionTodoCommand;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.focus.service.model.FocusSessionStatusChangeResult;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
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

@WebMvcTest(FocusController.class)
@Import({SecurityConfig.class, FocusControllerTest.JwtTestConfig.class})
@ActiveProfiles("test")
class FocusControllerTest {
  private static final String PATH = "/api/v1/focus-sessions";
  private static final String USER_ID = "user-id";
  private static final long LOGIN_SESSION_ID = 10L;
  private static final Instant NOW = Instant.parse("2026-11-30T00:00:00Z");

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenProvider accessTokenProvider;

  @MockitoBean private LoginSessionService loginSessionService;
  @MockitoBean private FocusFacade focusFacade;

  @Test
  @DisplayName("인증된 사용자가 유효한 요청을 보내면 문자열 sessionId와 공통 메타데이터를 반환한다")
  void startsFocusSession() throws Exception {
    // given
    String token = accessToken();
    StartFocusSessionCommand command = new StartFocusSessionCommand(USER_ID, 25, 5, 4, 1L);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.startSession(command))
        .thenReturn(new FocusSessionResult("session_01J9ABCDEF"));

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "focusMinutes": 25,
                                                  "breakMinutes": 5,
                                                  "repeatCount": 4,
                                                  "todoId": 1
                                                }
                                                """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.sessionId").value("session_01J9ABCDEF"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).startSession(command);
  }

  @Test
  @DisplayName("집중시간이 0이면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidFocusMinutes() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                                {
                                                  "focusMinutes": 0,
                                                  "breakMinutes": 5,
                                                  "repeatCount": 4
                                                }
                                                """));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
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
                                                  "focusMinutes": 25,
                                                  "breakMinutes": 5,
                                                  "repeatCount": 4
                                                }
                                                """));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("인증된 사용자가 To-do 연결 요청을 보내면 세션 상태와 설정값을 반환한다")
  void linksTodoToFocusSession() throws Exception {
    // given
    String token = accessToken();
    String sessionId = "session_01J9ABCDEF";
    LinkFocusSessionTodoCommand command = new LinkFocusSessionTodoCommand(USER_ID, sessionId, 1L);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.linkTodo(command))
        .thenReturn(
            new FocusSessionTodoLinkResult(
                sessionId,
                FocusSessionStatus.FOCUSING,
                25,
                5,
                4,
                OffsetDateTime.parse("2026-10-06T01:00:00Z")));

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/" + sessionId + "/todo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"todoId\":1}"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.sessionId").value(sessionId))
        .andExpect(jsonPath("$.data.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.focusMinutes").value(25))
        .andExpect(jsonPath("$.data.breakMinutes").value(5))
        .andExpect(jsonPath("$.data.repeatCount").value(4))
        .andExpect(jsonPath("$.data.startedAt").value("2026-10-06T01:00:00Z"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).linkTodo(command);
  }

  @Test
  @DisplayName("To-do ID가 양수가 아니면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidTodoIdForLink() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/session_01J9ABCDEF/todo")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"todoId\":0}"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("인증된 사용자가 상태 변경을 요청하면 서버 기준 회차와 타이머를 반환한다")
  void updatesFocusSessionStatus() throws Exception {
    String token = accessToken();
    String sessionId = "session_01J9ABCDEF";
    ChangeFocusSessionStatusCommand command =
        new ChangeFocusSessionStatusCommand(USER_ID, sessionId, FocusSessionAction.PAUSE);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.changeStatus(command))
        .thenReturn(
            new FocusSessionStatusChangeResult(
                sessionId,
                FocusSessionStatus.FOCUSING,
                FocusSessionStatus.PAUSED,
                FocusSessionAction.PAUSE,
                OffsetDateTime.parse("2026-11-30T00:00:10Z"),
                OffsetDateTime.parse("2026-11-30T00:00:10Z"),
                2,
                3,
                2,
                900,
                null));

    mockMvc
        .perform(
            patch(PATH + "/" + sessionId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"PAUSE\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.sessionId").value(sessionId))
        .andExpect(jsonPath("$.data.previousStatus").value("FOCUSING"))
        .andExpect(jsonPath("$.data.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.action").value("PAUSE"))
        .andExpect(jsonPath("$.data.currentCycle").value(2))
        .andExpect(jsonPath("$.data.remainingCycles").value(2))
        .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(900))
        .andExpect(jsonPath("$.data.phaseEndsAt").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists());
    verify(focusFacade).changeStatus(command);
  }

  @Test
  @DisplayName("알 수 없는 상태 변경 동작은 400 INVALID_REQUEST로 거부한다")
  void rejectsUnknownStatusAction() throws Exception {
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    mockMvc
        .perform(
            patch(PATH + "/session_01J9ABCDEF/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"INVALID\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("인증된 사용자가 세션 연장을 요청하면 데이터 없이 공통 메타데이터를 반환한다")
  void extendsFocusSession() throws Exception {
    String token = accessToken();
    String sessionId = "session_01J9ABCDEF";
    ExtendFocusSessionCommand command = new ExtendFocusSessionCommand(USER_ID, sessionId, 5);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    mockMvc
        .perform(
            post(PATH + "/" + sessionId + "/extension")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"extensionMinute\":5}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).extendSession(command);
  }

  @Test
  @DisplayName("양수가 아닌 연장 시간은 400 INVALID_REQUEST로 거부한다")
  void rejectsNonPositiveExtensionMinute() throws Exception {
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    mockMvc
        .perform(
            post(PATH + "/session_01J9ABCDEF/extension")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"extensionMinute\":0}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
  }

  private String accessToken() {
    return accessTokenProvider.issue(USER_ID, LOGIN_SESSION_ID, NOW.plusSeconds(600));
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
