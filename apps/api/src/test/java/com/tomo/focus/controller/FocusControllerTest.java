package com.tomo.focus.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tomo.common.auth.config.SecurityConfig;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.focus.service.FocusFacade;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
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
