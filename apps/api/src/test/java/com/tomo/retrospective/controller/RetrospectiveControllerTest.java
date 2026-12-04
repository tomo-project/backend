package com.tomo.retrospective.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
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
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.focus.exception.FocusErrorCode;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.service.RetrospectiveFacade;
import com.tomo.retrospective.service.command.CreateFocusReflectionCommand;
import com.tomo.retrospective.service.command.UpdateFocusReflectionCommand;
import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import com.tomo.retrospective.service.model.FocusReflectionDetailResult;
import com.tomo.user.service.LoginSessionService;
import io.jsonwebtoken.Jwts;
import java.time.Clock;
import java.time.Instant;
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

@WebMvcTest(RetrospectiveController.class)
@Import({SecurityConfig.class, RetrospectiveControllerTest.JwtTestConfig.class})
@ActiveProfiles("test")
class RetrospectiveControllerTest {
  private static final String CREATE_PATH_TEMPLATE = "/api/v1/focus-records/{sessionId}/reflection";
  private static final String UPDATE_PATH_TEMPLATE = "/api/v1/focus-records/{recordId}/reflection";
  private static final String DETAIL_PATH_TEMPLATE = "/api/v1/focus-records/{recordId}";
  private static final String USER_ID = "user-id";
  private static final String SESSION_ID = "session_01J9ABCDEF";
  private static final Long RECORD_ID = 1L;
  private static final long LOGIN_SESSION_ID = 10L;
  private static final Instant NOW = Instant.parse("2026-11-30T00:00:00Z");

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessTokenProvider accessTokenProvider;

  @MockitoBean private LoginSessionService loginSessionService;
  @MockitoBean private RetrospectiveFacade retrospectiveFacade;

  @Test
  @DisplayName("집중 회고를 작성하면 생성된 recordId와 공통 응답을 반환한다")
  void createsFocusReflection() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.createReflection(any(CreateFocusReflectionCommand.class)))
        .thenReturn(new FocusReflectionCreateResult(1L));

    // when
    ResultActions result =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "focusScore": 4,
                      "distractions": [
                        "SMARTPHONE_SNS",
                        "FATIGUE"
                      ],
                      "otherDistraction": "택배 도착",
                      "note": "계획한 내용을 대부분 완료했다."
                    }
                    """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.recordId").value(1))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(retrospectiveFacade)
        .createReflection(
            new CreateFocusReflectionCommand(
                USER_ID,
                SESSION_ID,
                4,
                List.of(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE),
                "택배 도착",
                "계획한 내용을 대부분 완료했다."));
  }

  @Test
  @DisplayName("필수 필드인 focusScore만 전달해도 집중 회고를 작성한다")
  void createsFocusReflectionWithRequiredFieldsOnly() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.createReflection(any(CreateFocusReflectionCommand.class)))
        .thenReturn(new FocusReflectionCreateResult(2L));

    // when
    ResultActions result =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "focusScore": 5
                    }
                    """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.recordId").value(2));
    verify(retrospectiveFacade)
        .createReflection(
            new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 5, null, null, null));
  }

  @Test
  @DisplayName("요청 본문이 없으면 400 INVALID_REQUEST를 반환한다")
  void rejectsMissingRequestBody() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON));

    // then
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(CommonErrorCode.INVALID_REQUEST.code()));
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("focusScore가 누락되거나 범위를 벗어나면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidFocusScore() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions missingResult =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"));
    ResultActions outOfRangeResult =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "focusScore": 6
                    }
                    """));

    // then
    missingResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(CommonErrorCode.INVALID_REQUEST.code()));
    outOfRangeResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(CommonErrorCode.INVALID_REQUEST.code()));
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("distractions에 허용되지 않은 방해요소 코드나 null이 있으면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidDistractionValue() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions unknownResult =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "focusScore": 4,
                      "distractions": ["UNKNOWN_CODE"]
                    }
                    """));
    ResultActions nullElementResult =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "focusScore": 4,
                      "distractions": ["FATIGUE", null]
                    }
                    """));

    // then
    unknownResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(CommonErrorCode.INVALID_REQUEST.code()));
    nullElementResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(CommonErrorCode.INVALID_REQUEST.code()));
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("인증 토큰이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsUnauthenticatedRequest() throws Exception {
    // given
    String body = "{\"focusScore\": 4}";

    // when
    ResultActions result =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("다른 사용자의 집중 세션이면 403 FOCUS_RECORD_CREATE_FORBIDDEN을 반환한다")
  void returnsForbiddenWhenSessionOwnedByAnotherUser() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.createReflection(any(CreateFocusReflectionCommand.class)))
        .thenThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_CREATE_FORBIDDEN));

    // when
    ResultActions result =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));

    // then
    result
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code")
                .value(FocusRecordErrorCode.FOCUS_RECORD_CREATE_FORBIDDEN.code()));
  }

  @Test
  @DisplayName("집중 세션이 존재하지 않으면 404 FOCUS_SESSION_NOT_FOUND를 반환한다")
  void returnsNotFoundWhenSessionMissing() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.createReflection(any(CreateFocusReflectionCommand.class)))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_NOT_FOUND));

    // when
    ResultActions result =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));

    // then
    result
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(FocusErrorCode.FOCUS_SESSION_NOT_FOUND.code()));
  }

  @Test
  @DisplayName("이미 회고가 존재하거나 세션이 종료되지 않았으면 409 오류를 반환한다")
  void returnsConflictForAlreadyExistsOrNotCompleted() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.createReflection(any(CreateFocusReflectionCommand.class)))
        .thenThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_ALREADY_EXISTS))
        .thenThrow(new BusinessException(FocusErrorCode.FOCUS_SESSION_NOT_COMPLETED));

    // when
    ResultActions alreadyExistsResult =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));
    ResultActions notCompletedResult =
        mockMvc.perform(
            post(CREATE_PATH_TEMPLATE, SESSION_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));

    // then
    alreadyExistsResult
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code")
                .value(FocusRecordErrorCode.FOCUS_RECORD_ALREADY_EXISTS.code()));
    notCompletedResult
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code").value(FocusErrorCode.FOCUS_SESSION_NOT_COMPLETED.code()));
  }

  @Test
  @DisplayName("집중 회고를 수정하면 data 없이 공통 성공 응답을 반환하고 모든 명시 필드를 전달한다")
  void updatesFocusReflectionWithAllFields() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "focusScore": 4,
                      "distractions": [
                        "SMARTPHONE_SNS",
                        "FATIGUE"
                      ],
                      "otherDistraction": "택배 도착",
                      "note": "계획한 내용을 대부분 완료했다."
                    }
                    """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(retrospectiveFacade)
        .updateReflection(
            new UpdateFocusReflectionCommand(
                USER_ID,
                RECORD_ID,
                4,
                List.of(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE),
                "택배 도착",
                "계획한 내용을 대부분 완료했다.",
                Set.of(
                    UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
                    UpdateFocusReflectionCommand.Field.DISTRACTIONS,
                    UpdateFocusReflectionCommand.Field.OTHER_DISTRACTION,
                    UpdateFocusReflectionCommand.Field.NOTE)));
  }

  @Test
  @DisplayName("집중 회고 부분 수정 시 생략된 필드와 명시적 null 필드를 구분해 Command에 전달한다")
  void updatesFocusReflectionDistinguishingOmittedAndExplicitNullFields() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions result =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "distractions": null,
                      "otherDistraction": null
                    }
                    """));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());
    verify(retrospectiveFacade)
        .updateReflection(
            new UpdateFocusReflectionCommand(
                USER_ID,
                RECORD_ID,
                null,
                null,
                null,
                null,
                Set.of(
                    UpdateFocusReflectionCommand.Field.DISTRACTIONS,
                    UpdateFocusReflectionCommand.Field.OTHER_DISTRACTION)));
  }

  @Test
  @DisplayName("수정 요청 본문이 없거나 recordId·focusScore·distractions 형식이 잘못되면 400 INVALID_REQUEST를 반환한다")
  void rejectsInvalidUpdateRequests() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);

    // when
    ResultActions missingBodyResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON));
    ResultActions outOfRangeScoreResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 0}"));
    ResultActions nonArrayDistractionsResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"distractions\": \"SMARTPHONE_SNS\"}"));
    ResultActions nullDistractionElementResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"distractions\": [\"FATIGUE\", null]}"));
    ResultActions invalidRecordIdResult =
        mockMvc.perform(
            patch("/api/v1/focus-records/abc/reflection")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));

    // then
    for (ResultActions result :
        List.of(
            missingBodyResult,
            outOfRangeScoreResult,
            nonArrayDistractionsResult,
            nullDistractionElementResult,
            invalidRecordIdResult)) {
      result
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value(CommonErrorCode.INVALID_REQUEST.code()));
    }
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("수정 요청에 인증 토큰이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsUnauthenticatedUpdateRequest() throws Exception {
    // given
    String body = "{\"focusScore\": 4}";

    // when
    ResultActions result =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("수정 권한 없음, 대상 없음, 동시 수정 충돌 예외를 각각의 HTTP 상태와 에러 코드로 반환한다")
  void returnsDomainErrorsOnUpdate() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    doThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_FORBIDDEN))
        .doThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND))
        .doThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_CONFLICT))
        .when(retrospectiveFacade)
        .updateReflection(any(UpdateFocusReflectionCommand.class));

    // when
    ResultActions forbiddenResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));
    ResultActions notFoundResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));
    ResultActions conflictResult =
        mockMvc.perform(
            patch(UPDATE_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\": 4}"));

    // then
    forbiddenResult
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code")
                .value(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_FORBIDDEN.code()));
    notFoundResult
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code").value(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND.code()));
    conflictResult
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code")
                .value(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_CONFLICT.code()));
  }

  @Test
  @DisplayName("집중 회고 상세를 조회하면 세션 ID·점수·방해요소·기타 방해요소·한 줄 회고를 반환한다")
  void getsFocusReflectionDetail() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.getReflectionDetail(USER_ID, RECORD_ID))
        .thenReturn(
            new FocusReflectionDetailResult(
                SESSION_ID,
                4,
                List.of(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE),
                "택배 도착",
                "계획한 내용을 대부분 완료했다."));

    // when
    ResultActions result =
        mockMvc.perform(
            get(DETAIL_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    result
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.sessionId").value(SESSION_ID))
        .andExpect(jsonPath("$.data.focusScore").value(4))
        .andExpect(jsonPath("$.data.distractions[0]").value("SMARTPHONE_SNS"))
        .andExpect(jsonPath("$.data.distractions[1]").value("FATIGUE"))
        .andExpect(jsonPath("$.data.otherDistraction").value("택배 도착"))
        .andExpect(jsonPath("$.data.note").value("계획한 내용을 대부분 완료했다."))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    verify(retrospectiveFacade).getReflectionDetail(USER_ID, RECORD_ID);
  }

  @Test
  @DisplayName("상세 조회 시 recordId가 숫자가 아니거나 유효하지 않으면 400 INVALID_RECORD_ID를 반환한다")
  void returnsInvalidRecordIdOnDetailRequest() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.getReflectionDetail(USER_ID, 0L))
        .thenThrow(new BusinessException(FocusRecordErrorCode.INVALID_RECORD_ID));

    // when
    ResultActions nonNumericResult =
        mockMvc.perform(
            get("/api/v1/focus-records/abc").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    ResultActions zeroIdResult =
        mockMvc.perform(
            get(DETAIL_PATH_TEMPLATE, 0L).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    nonNumericResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(FocusRecordErrorCode.INVALID_RECORD_ID.code()));
    zeroIdResult
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value(FocusRecordErrorCode.INVALID_RECORD_ID.code()));
  }

  @Test
  @DisplayName("상세 조회 요청에 인증 토큰이 없으면 401 INVALID_ACCESS_TOKEN을 반환한다")
  void rejectsUnauthenticatedDetailRequest() throws Exception {
    // given

    // when
    ResultActions result = mockMvc.perform(get(DETAIL_PATH_TEMPLATE, RECORD_ID));

    // then
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_ACCESS_TOKEN"));
    verifyNoInteractions(retrospectiveFacade);
  }

  @Test
  @DisplayName("상세 조회 권한 없음과 대상 없음 예외를 각각의 HTTP 상태와 에러 코드로 반환한다")
  void returnsDomainErrorsOnDetailRequest() throws Exception {
    // given
    String token = accessToken();
    when(loginSessionService.isValidAccessSession(USER_ID, LOGIN_SESSION_ID)).thenReturn(true);
    when(retrospectiveFacade.getReflectionDetail(USER_ID, RECORD_ID))
        .thenThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_VIEW_FORBIDDEN))
        .thenThrow(new BusinessException(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND));

    // when
    ResultActions forbiddenResult =
        mockMvc.perform(
            get(DETAIL_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    ResultActions notFoundResult =
        mockMvc.perform(
            get(DETAIL_PATH_TEMPLATE, RECORD_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));

    // then
    forbiddenResult
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code")
                .value(FocusRecordErrorCode.FOCUS_RECORD_VIEW_FORBIDDEN.code()));
    notFoundResult
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(
            jsonPath("$.error.code").value(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND.code()));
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
