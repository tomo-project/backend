package com.tomo.focus.controller;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tomo.common.auth.config.SecurityConfig;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.common.exception.BusinessException;
import com.tomo.focus.entity.FocusSessionAction;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.focus.service.FocusFacade;
import com.tomo.focus.service.command.ChangeFocusSessionStatusCommand;
import com.tomo.focus.service.command.ExtendFocusSessionCommand;
import com.tomo.focus.service.command.LinkFocusSessionTodoCommand;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.focus.service.model.ActiveFocusSessionDetails;
import com.tomo.focus.service.model.ActiveFocusSessionResult;
import com.tomo.focus.service.model.FocusSessionDetailResult;
import com.tomo.focus.service.model.FocusSessionListItemResult;
import com.tomo.focus.service.model.FocusSessionListResult;
import com.tomo.focus.service.model.FocusSessionPeriod;
import com.tomo.focus.service.model.FocusSessionResult;
import com.tomo.focus.service.model.FocusSessionStatusChangeResult;
import com.tomo.focus.service.model.FocusSessionTodoLinkResult;
import com.tomo.focus.service.query.FocusSessionListQuery;
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
  @DisplayName("활성 집중 세션이 있으면 세션 상태·타이머와 서버 시각을 반환한다")
  void getsActiveFocusSession() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.findActiveSession(USER_ID))
        .thenReturn(
            new ActiveFocusSessionResult(
                new ActiveFocusSessionDetails(
                    "session_01J9ABCDEF",
                    FocusSessionStatus.FOCUSING,
                    25,
                    5,
                    4,
                    1,
                    4,
                    4,
                    900,
                    OffsetDateTime.parse("2026-10-13T01:25:00Z"),
                    OffsetDateTime.parse("2026-10-13T01:00:00Z"),
                    12L,
                    "API 명세서 작성",
                    "백엔드"),
                OffsetDateTime.parse("2026-10-13T01:10:00Z")));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/active").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.sessionId").value("session_01J9ABCDEF"))
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.focusMinutes").value(25))
        .andExpect(jsonPath("$.data.session.breakMinutes").value(5))
        .andExpect(jsonPath("$.data.session.repeatCount").value(4))
        .andExpect(jsonPath("$.data.session.currentCycle").value(1))
        .andExpect(jsonPath("$.data.session.totalCycles").value(4))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(4))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(900))
        .andExpect(jsonPath("$.data.session.phaseEndsAt").value("2026-10-13T01:25:00Z"))
        .andExpect(jsonPath("$.data.session.startedAt").value("2026-10-13T01:00:00Z"))
        .andExpect(jsonPath("$.data.session.todoId").value(12))
        .andExpect(jsonPath("$.data.session.todoTitle").value("API 명세서 작성"))
        .andExpect(jsonPath("$.data.session.categoryName").value("백엔드"))
        .andExpect(jsonPath("$.data.serverTime").value("2026-10-13T01:10:00Z"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).findActiveSession(USER_ID);
  }

  @Test
  @DisplayName("PAUSED 활성 집중 세션 조회 시 phaseEndsAt을 명시적으로 null로 반환한다")
  void getsPausedActiveFocusSessionWithNullPhaseEndsAt() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.findActiveSession(USER_ID))
        .thenReturn(
            new ActiveFocusSessionResult(
                new ActiveFocusSessionDetails(
                    "session_01J9ABCDEF",
                    FocusSessionStatus.PAUSED,
                    25,
                    5,
                    4,
                    2,
                    4,
                    3,
                    600,
                    null,
                    OffsetDateTime.parse("2026-10-13T01:00:00Z"),
                    null,
                    null,
                    null),
                OffsetDateTime.parse("2026-10-13T01:40:00Z")));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/active").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(600))
        .andExpect(jsonPath("$.data.session", hasKey("phaseEndsAt")))
        .andExpect(jsonPath("$.data.session.phaseEndsAt").value(nullValue()))
        .andExpect(jsonPath("$.data.session", hasKey("todoId")))
        .andExpect(jsonPath("$.data.session.todoId").value(nullValue()))
        .andExpect(jsonPath("$.data.session", hasKey("todoTitle")))
        .andExpect(jsonPath("$.data.session.todoTitle").value(nullValue()))
        .andExpect(jsonPath("$.data.session", hasKey("categoryName")))
        .andExpect(jsonPath("$.data.session.categoryName").value(nullValue()))
        .andExpect(jsonPath("$.data.serverTime").value("2026-10-13T01:40:00Z"));
  }

  @Test
  @DisplayName("활성 집중 세션이 없으면 200 OK와 data.session null을 반환하고 serverTime은 생략한다")
  void getsNullWhenNoActiveFocusSession() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.findActiveSession(USER_ID)).thenReturn(ActiveFocusSessionResult.empty());

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/active").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data", hasKey("session")))
        .andExpect(jsonPath("$.data.session").value(nullValue()))
        .andExpect(jsonPath("$.data", not(hasKey("serverTime"))))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).findActiveSession(USER_ID);
  }

  @Test
  @DisplayName("활성 세션 조회에 Access Token이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsMissingTokenForActiveSession() throws Exception {
    // when
    ResultActions result = mockMvc.perform(get(PATH + "/active"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("활성 세션 조회 권한이 없으면 403 FOCUS_SESSION_VIEW_FORBIDDEN을 반환한다")
  void rejectsForbiddenActiveSessionView() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.findActiveSession(USER_ID))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_VIEW_FORBIDDEN));

    // when
    ResultActions result =
        mockMvc.perform(get(PATH + "/active").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_VIEW_FORBIDDEN"));
  }

  @Test
  @DisplayName("집중 세션 목록 조회 시 세션 목록과 페이지 정보를 반환하고 null 필드를 유지한다")
  void getsFocusSessionList() throws Exception {
    // given
    String token = accessToken();
    FocusSessionListQuery expectedQuery =
        new FocusSessionListQuery(
            USER_ID, FocusSessionPeriod.WEEK, LocalDate.of(2026, 10, 13), 0, 20);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.getSessionList(expectedQuery))
        .thenReturn(
            new FocusSessionListResult(
                List.of(
                    new FocusSessionListItemResult(
                        "session_01J9ABCDEF",
                        FocusSessionStatus.COMPLETED,
                        25,
                        5,
                        4,
                        4,
                        100,
                        "API 명세서 작성",
                        1L,
                        "집중이 잘 되었음",
                        OffsetDateTime.parse("2026-10-13T01:00:00Z"),
                        OffsetDateTime.parse("2026-10-13T02:55:00Z")),
                    new FocusSessionListItemResult(
                        "session_02J9ABCDEF",
                        FocusSessionStatus.STOPPED,
                        25,
                        5,
                        4,
                        1,
                        30,
                        null,
                        null,
                        null,
                        OffsetDateTime.parse("2026-10-12T01:00:00Z"),
                        OffsetDateTime.parse("2026-10-12T01:30:00Z"))),
                0,
                20,
                2,
                1));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH + "/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("period", "WEEK")
                .param("date", "2026-10-13")
                .param("page", "0")
                .param("size", "20"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.length()").value(2))
        .andExpect(jsonPath("$.data.session[0].sessionId").value("session_01J9ABCDEF"))
        .andExpect(jsonPath("$.data.session[0].status").value("COMPLETED"))
        .andExpect(jsonPath("$.data.session[0].focusMinutes").value(25))
        .andExpect(jsonPath("$.data.session[0].breakMinutes").value(5))
        .andExpect(jsonPath("$.data.session[0].repeatCount").value(4))
        .andExpect(jsonPath("$.data.session[0].currentCount").value(4))
        .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(100))
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("API 명세서 작성"))
        .andExpect(jsonPath("$.data.session[0].recordId").value(1))
        .andExpect(jsonPath("$.data.session[0].reflection").value("집중이 잘 되었음"))
        .andExpect(jsonPath("$.data.session[0].startedAt").value("2026-10-13T01:00:00Z"))
        .andExpect(jsonPath("$.data.session[0].endedAt").value("2026-10-13T02:55:00Z"))
        .andExpect(jsonPath("$.data.session[1]", hasKey("todoTitle")))
        .andExpect(jsonPath("$.data.session[1].currentCount").value(1))
        .andExpect(jsonPath("$.data.session[1].todoTitle").value(nullValue()))
        .andExpect(jsonPath("$.data.session[1]", hasKey("recordId")))
        .andExpect(jsonPath("$.data.session[1].recordId").value(nullValue()))
        .andExpect(jsonPath("$.data.session[1]", hasKey("reflection")))
        .andExpect(jsonPath("$.data.session[1].reflection").value(nullValue()))
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20))
        .andExpect(jsonPath("$.data.totalElements").value(2))
        .andExpect(jsonPath("$.data.completedCount").value(1))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).getSessionList(expectedQuery);
  }

  @Test
  @DisplayName("집중 세션 목록 조회 시 todoId만 전달하면 period 없이 해당 To-do의 세션을 조회한다")
  void getsFocusSessionListByTodoIdWithoutPeriod() throws Exception {
    // given
    String token = accessToken();
    FocusSessionListQuery expectedQuery =
        new FocusSessionListQuery(USER_ID, null, null, 12L, 0, 10);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.getSessionList(expectedQuery))
        .thenReturn(
            new FocusSessionListResult(
                List.of(
                    new FocusSessionListItemResult(
                        "session_01J9ABCDEF",
                        FocusSessionStatus.COMPLETED,
                        25,
                        5,
                        2,
                        2,
                        50,
                        "디자인 컨셉 정리",
                        null,
                        null,
                        OffsetDateTime.parse("2026-10-13T01:30:00Z"),
                        OffsetDateTime.parse("2026-10-13T02:25:00Z"))),
                0,
                10,
                1,
                1));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH + "/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("todoId", "12")
                .param("page", "0")
                .param("size", "10"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.length()").value(1))
        .andExpect(jsonPath("$.data.session[0].currentCount").value(2))
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("디자인 컨셉 정리"));
    verify(focusFacade).getSessionList(expectedQuery);
  }

  @Test
  @DisplayName("집중 세션 목록 조회 결과가 비어 있어도 200 OK와 빈 배열을 반환한다")
  void getsEmptyFocusSessionList() throws Exception {
    // given
    String token = accessToken();
    FocusSessionListQuery expectedQuery =
        new FocusSessionListQuery(USER_ID, FocusSessionPeriod.DAY, null, null, null);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.getSessionList(expectedQuery))
        .thenReturn(new FocusSessionListResult(List.of(), 0, 20, 0, 0));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH + "/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("period", "DAY"));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session").isArray())
        .andExpect(jsonPath("$.data.session.length()").value(0))
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20))
        .andExpect(jsonPath("$.data.totalElements").value(0))
        .andExpect(jsonPath("$.data.completedCount").value(0));
    verify(focusFacade).getSessionList(expectedQuery);
  }

  @Test
  @DisplayName("집중 세션 목록 조회 시 period가 누락되면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingPeriodForSessionList() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH + "/sessionList").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("집중 세션 목록 조회 시 period 또는 date 형식이 잘못되면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidPeriodOrDateForSessionList() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions invalidPeriodResult =
        mockMvc.perform(
            get(PATH + "/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("period", "YEAR"));
    ResultActions invalidDateResult =
        mockMvc.perform(
            get(PATH + "/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .param("period", "DAY")
                .param("date", "2026/10/13"));

    // then
    invalidPeriodResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    invalidDateResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("집중 세션 목록 조회에 Access Token이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsMissingTokenForSessionList() throws Exception {
    // when
    ResultActions result = mockMvc.perform(get(PATH + "/sessionList").param("period", "WEEK"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("집중 세션 상세 조회 시 완료 회차·누적 시간·To-do 제목과 공통 메타데이터를 반환한다")
  void getsFocusSessionDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.getSessionDetail(USER_ID, "session_01J9ABCDEF"))
        .thenReturn(
            new FocusSessionDetailResult(
                "session_01J9ABCDEF",
                FocusSessionStatus.COMPLETED,
                25,
                5,
                4,
                4,
                100,
                10,
                15,
                12L,
                "API 명세서 작성",
                1L,
                OffsetDateTime.parse("2026-10-06T01:00:00Z"),
                OffsetDateTime.parse("2026-10-06T03:05:00Z")));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH + "/sessionList/session_01J9ABCDEF")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.sessionId").value("session_01J9ABCDEF"))
        .andExpect(jsonPath("$.data.status").value("COMPLETED"))
        .andExpect(jsonPath("$.data.focusMinutes").value(25))
        .andExpect(jsonPath("$.data.breakMinutes").value(5))
        .andExpect(jsonPath("$.data.repeatCount").value(4))
        .andExpect(jsonPath("$.data.currentCount").value(4))
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(100))
        .andExpect(jsonPath("$.data.totalPausedMinutes").value(10))
        .andExpect(jsonPath("$.data.totalBreakMinutes").value(15))
        .andExpect(jsonPath("$.data.todoId").value(12))
        .andExpect(jsonPath("$.data.todoTitle").value("API 명세서 작성"))
        .andExpect(jsonPath("$.data.recordId").value(1))
        .andExpect(jsonPath("$.data.startedAt").value("2026-10-06T01:00:00Z"))
        .andExpect(jsonPath("$.data.endedAt").value("2026-10-06T03:05:00Z"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(focusFacade).getSessionDetail(USER_ID, "session_01J9ABCDEF");
  }

  @Test
  @DisplayName("연결된 To-do가 없는 집중 세션 상세 조회는 todoTitle을 명시적으로 null로 반환한다")
  void getsFocusSessionDetailWithNullTodoTitle() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.getSessionDetail(USER_ID, "session_01J9ABCDEF"))
        .thenReturn(
            new FocusSessionDetailResult(
                "session_01J9ABCDEF",
                FocusSessionStatus.STOPPED,
                25,
                5,
                4,
                0,
                12,
                0,
                0,
                null,
                null,
                null,
                OffsetDateTime.parse("2026-10-06T01:00:00Z"),
                OffsetDateTime.parse("2026-10-06T01:12:00Z")));

    // when
    ResultActions result =
        mockMvc.perform(
            get(PATH + "/sessionList/session_01J9ABCDEF")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentCount").value(0))
        .andExpect(jsonPath("$.data", hasKey("todoId")))
        .andExpect(jsonPath("$.data.todoId").value(nullValue()))
        .andExpect(jsonPath("$.data", hasKey("todoTitle")))
        .andExpect(jsonPath("$.data.todoTitle").value(nullValue()))
        .andExpect(jsonPath("$.data", hasKey("recordId")))
        .andExpect(jsonPath("$.data.recordId").value(nullValue()));
  }

  @Test
  @DisplayName("집중 세션 상세 조회 오류 코드는 400·403·404·409 상태와 커스텀 에러 코드로 응답한다")
  void mapsFocusSessionDetailErrors() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(focusFacade.getSessionDetail(USER_ID, "invalid-id"))
        .thenThrow(new BusinessException(FocusErrorCode.INVALID_SESSION_ID));
    when(focusFacade.getSessionDetail(USER_ID, "session_forbidden"))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_RECORD_VIEW_FORBIDDEN));
    when(focusFacade.getSessionDetail(USER_ID, "session_missing"))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_NOT_FOUND));
    when(focusFacade.getSessionDetail(USER_ID, "session_active"))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_RECORD_NOT_READY));

    // when
    ResultActions badRequestResult =
        mockMvc.perform(
            get(PATH + "/sessionList/invalid-id")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    ResultActions forbiddenResult =
        mockMvc.perform(
            get(PATH + "/sessionList/session_forbidden")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    ResultActions notFoundResult =
        mockMvc.perform(
            get(PATH + "/sessionList/session_missing")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    ResultActions conflictResult =
        mockMvc.perform(
            get(PATH + "/sessionList/session_active")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    badRequestResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_SESSION_ID"));
    forbiddenResult
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_RECORD_VIEW_FORBIDDEN"));
    notFoundResult
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_NOT_FOUND"));
    conflictResult
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_RECORD_NOT_READY"));
  }

  @Test
  @DisplayName("집중 세션 상세 조회에 Access Token이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsMissingTokenForSessionDetail() throws Exception {
    // when
    ResultActions result = mockMvc.perform(get(PATH + "/sessionList/session_01J9ABCDEF"));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(focusFacade);
  }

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
    // given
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

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/" + sessionId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"PAUSE\"}"));

    // then
    result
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
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(PATH + "/session_01J9ABCDEF/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"INVALID\"}"));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    verifyNoInteractions(focusFacade);
  }

  @Test
  @DisplayName("인증된 사용자가 세션 연장을 요청하면 데이터 없이 공통 메타데이터를 반환한다")
  void extendsFocusSession() throws Exception {
    // given
    String token = accessToken();
    String sessionId = "session_01J9ABCDEF";
    ExtendFocusSessionCommand command = new ExtendFocusSessionCommand(USER_ID, sessionId, 5);
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH + "/" + sessionId + "/extension")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"extensionMinute\":5}"));

    // then
    result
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
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(PATH + "/session_01J9ABCDEF/extension")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"extensionMinute\":0}"));

    // then
    result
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
