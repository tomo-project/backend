package com.tomo.qa.retrospective;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.common.exception.BusinessException;
import com.tomo.focus.entity.FocusInterval;
import com.tomo.focus.entity.FocusIntervalKind;
import com.tomo.focus.entity.FocusRound;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.repository.FocusIntervalRepository;
import com.tomo.focus.repository.FocusRoundRepository;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.service.RetrospectiveCommandService;
import com.tomo.retrospective.service.command.UpdateFocusReflectionCommand;
import com.tomo.retrospective.service.model.FocusReflectionUpdateTarget;
import com.tomo.user.entity.LoginSession;
import com.tomo.user.entity.User;
import com.tomo.user.repository.LoginSessionRepository;
import com.tomo.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RetrospectiveQaIntegrationTest {
  private static final String REFLECTION_PATH = "/api/v1/focus-records/{sessionId}/reflection";
  private static final String UPDATE_REFLECTION_PATH =
      "/api/v1/focus-records/{recordId}/reflection";
  private static final String RECORD_DETAIL_PATH = "/api/v1/focus-records/{recordId}";
  private static final String FOCUS_SESSION_DETAIL_PATH =
      "/api/v1/focus-sessions/sessionList/{sessionId}";
  private static final String FOCUS_STATISTICS_PATH = "/api/v1/statistics/focus";
  private static final ZoneId KST_ZONE = ZoneId.of("Asia/Seoul");

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private AccessTokenProvider accessTokenProvider;
  @Autowired private UserRepository userRepository;
  @Autowired private LoginSessionRepository loginSessionRepository;
  @Autowired private FocusSessionRepository focusSessionRepository;
  @Autowired private FocusRoundRepository focusRoundRepository;
  @Autowired private FocusIntervalRepository focusIntervalRepository;
  @Autowired private RetrospectiveCommandService retrospectiveCommandService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private Clock clock;

  @MockitoBean private RedissonClient redissonClient;

  private final List<String> createdUserIds = new ArrayList<>();

  @AfterEach
  void cleanup() {
    for (String userId : createdUserIds) {
      jdbcTemplate.update(
          "DELETE FROM reflection_distractions WHERE focus_reflections_id IN "
              + "(SELECT fr.focus_reflections_id FROM focus_reflections fr "
              + "JOIN focus_sessions fs ON fr.session_id = fs.session_id WHERE fs.users_id = ?)",
          userId);
      jdbcTemplate.update(
          "DELETE FROM focus_reflections WHERE session_id IN "
              + "(SELECT session_id FROM focus_sessions WHERE users_id = ?)",
          userId);
      jdbcTemplate.update(
          "DELETE FROM focus_session_outbox WHERE session_id IN "
              + "(SELECT session_id FROM focus_sessions WHERE users_id = ?)",
          userId);
      jdbcTemplate.update(
          "DELETE FROM focus_intervals WHERE round_id IN "
              + "(SELECT r.round_id FROM focus_rounds r "
              + "JOIN focus_sessions s ON r.session_id = s.session_id WHERE s.users_id = ?)",
          userId);
      jdbcTemplate.update(
          "DELETE FROM focus_rounds WHERE session_id IN "
              + "(SELECT session_id FROM focus_sessions WHERE users_id = ?)",
          userId);
      jdbcTemplate.update("DELETE FROM focus_sessions WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM login_sessions WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM users WHERE users_id = ?", userId);
    }
    createdUserIds.clear();
  }

  @Test
  @DisplayName(
      "BE-25-1: COMPLETED·STOPPED 본인 세션에 회고를 작성하면 recordId를 반환하고 세션 원본·집중 시간·타 사용자 데이터는 변경하지 않는다")
  void createsReflectionOnCompletedAndStoppedSessionsWithoutMutatingSessionOrOtherUser()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String completedSessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String stoppedSessionIdA =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(40), 15);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    JsonNode completedDetailBefore = fetchSessionDetail(accountA, completedSessionIdA);
    JsonNode stoppedDetailBefore = fetchSessionDetail(accountA, stoppedSessionIdA);
    Map<String, Object> completedRowBefore = fetchSessionRow(completedSessionIdA);
    Map<String, Object> stoppedRowBefore = fetchSessionRow(stoppedSessionIdA);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    Map<String, Object> payload = new HashMap<>();
    payload.put("focusScore", 4);
    payload.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    payload.put("note", "계획완료");
    String requestJson = objectMapper.writeValueAsString(payload);

    // when
    MvcResult completedCreateResult =
        mockMvc
            .perform(
                post(REFLECTION_PATH, completedSessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(requestJson))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.recordId").isNumber())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    MvcResult stoppedCreateResult =
        mockMvc
            .perform(
                post(REFLECTION_PATH, stoppedSessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(requestJson))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.recordId").isNumber())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    // then
    long completedRecordId =
        objectMapper
            .readTree(completedCreateResult.getResponse().getContentAsString())
            .path("data")
            .path("recordId")
            .asLong();
    long stoppedRecordId =
        objectMapper
            .readTree(stoppedCreateResult.getResponse().getContentAsString())
            .path("data")
            .path("recordId")
            .asLong();
    assertThat(completedRecordId).isPositive();
    assertThat(stoppedRecordId).isPositive().isNotEqualTo(completedRecordId);

    mockMvc
        .perform(
            get(RECORD_DETAIL_PATH, completedRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.sessionId").value(completedSessionIdA))
        .andExpect(jsonPath("$.data.focusScore").value(4))
        .andExpect(jsonPath("$.data.distractions.length()").value(2))
        .andExpect(jsonPath("$.data.distractions[0]").value("SMARTPHONE_SNS"))
        .andExpect(jsonPath("$.data.distractions[1]").value("FATIGUE"))
        .andExpect(jsonPath("$.data.otherDistraction").isEmpty())
        .andExpect(jsonPath("$.data.note").value("계획완료"));

    mockMvc
        .perform(
            get(RECORD_DETAIL_PATH, stoppedRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.sessionId").value(stoppedSessionIdA))
        .andExpect(jsonPath("$.data.focusScore").value(4))
        .andExpect(jsonPath("$.data.distractions[0]").value("SMARTPHONE_SNS"))
        .andExpect(jsonPath("$.data.distractions[1]").value("FATIGUE"))
        .andExpect(jsonPath("$.data.note").value("계획완료"));

    Map<String, Object> completedReflectionRow = fetchReflectionRow(completedRecordId);
    assertThat(completedReflectionRow.get("session_id")).isEqualTo(completedSessionIdA);
    assertThat(((Number) completedReflectionRow.get("focus_score")).intValue()).isEqualTo(4);
    assertThat(completedReflectionRow.get("other_distraction")).isNull();
    assertThat(completedReflectionRow.get("note")).isEqualTo("계획완료");
    assertThat(fetchDistractionCodes(completedRecordId))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");

    Map<String, Object> stoppedReflectionRow = fetchReflectionRow(stoppedRecordId);
    assertThat(stoppedReflectionRow.get("session_id")).isEqualTo(stoppedSessionIdA);
    assertThat(((Number) stoppedReflectionRow.get("focus_score")).intValue()).isEqualTo(4);
    assertThat(fetchDistractionCodes(stoppedRecordId))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");

    assertThat(countReflectionsBySessionId(completedSessionIdA)).isEqualTo(1);
    assertThat(countReflectionsBySessionId(stoppedSessionIdA)).isEqualTo(1);
    assertThat(countReflectionsBySessionId(controlSessionIdB)).isZero();

    JsonNode completedDetailAfter = fetchSessionDetail(accountA, completedSessionIdA);
    JsonNode stoppedDetailAfter = fetchSessionDetail(accountA, stoppedSessionIdA);
    assertThat(completedDetailBefore.path("data").path("recordId").isNull()).isTrue();
    assertThat(stoppedDetailBefore.path("data").path("recordId").isNull()).isTrue();
    assertThat(completedDetailAfter.path("data").path("recordId").asLong())
        .isEqualTo(completedRecordId);
    assertThat(stoppedDetailAfter.path("data").path("recordId").asLong())
        .isEqualTo(stoppedRecordId);
    JsonNode completedBeforeWithoutRecordId =
        ((ObjectNode) completedDetailBefore.path("data").deepCopy()).without("recordId");
    JsonNode completedAfterWithoutRecordId =
        ((ObjectNode) completedDetailAfter.path("data").deepCopy()).without("recordId");
    JsonNode stoppedBeforeWithoutRecordId =
        ((ObjectNode) stoppedDetailBefore.path("data").deepCopy()).without("recordId");
    JsonNode stoppedAfterWithoutRecordId =
        ((ObjectNode) stoppedDetailAfter.path("data").deepCopy()).without("recordId");
    assertThat(completedAfterWithoutRecordId).isEqualTo(completedBeforeWithoutRecordId);
    assertThat(stoppedAfterWithoutRecordId).isEqualTo(stoppedBeforeWithoutRecordId);
    assertThat(fetchSessionRow(completedSessionIdA)).isEqualTo(completedRowBefore);
    assertThat(fetchSessionRow(stoppedSessionIdA)).isEqualTo(stoppedRowBefore);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-25-1: OTHER 선택·otherDistraction 조합과 선택값 생략 및 focusScore 경계값(1·5)을 각각 정상 저장한다")
  void createsReflectionWithOtherCombinationsOmittedOptionalFieldsAndScoreBoundaries()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(4)
            .truncatedTo(ChronoUnit.SECONDS);

    String otherWithTextSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String otherWithoutTextSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(30), 10);
    String textWithoutOtherSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt.plusMinutes(60), 25);
    String minimalSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(90), 20);

    Map<String, Object> otherWithTextPayload = new HashMap<>();
    otherWithTextPayload.put("focusScore", 1);
    otherWithTextPayload.put("distractions", List.of("OTHER"));
    otherWithTextPayload.put("otherDistraction", "택배 도착");
    otherWithTextPayload.put("note", "중단 후 재정비");

    Map<String, Object> otherWithoutTextPayload = new HashMap<>();
    otherWithoutTextPayload.put("focusScore", 5);
    otherWithoutTextPayload.put("distractions", List.of("OTHER"));

    Map<String, Object> textWithoutOtherPayload = new HashMap<>();
    textWithoutOtherPayload.put("focusScore", 3);
    textWithoutOtherPayload.put("distractions", List.of("NOISE"));
    textWithoutOtherPayload.put("otherDistraction", "복도 공사 소음");

    Map<String, Object> minimalPayload = Map.of("focusScore", 5);

    // when
    long otherWithTextRecordId =
        postReflection(accountA, otherWithTextSessionId, otherWithTextPayload);
    long otherWithoutTextRecordId =
        postReflection(accountA, otherWithoutTextSessionId, otherWithoutTextPayload);
    long textWithoutOtherRecordId =
        postReflection(accountA, textWithoutOtherSessionId, textWithoutOtherPayload);
    long minimalRecordId = postReflection(accountA, minimalSessionId, minimalPayload);

    // then
    Map<String, Object> otherWithTextRow = fetchReflectionRow(otherWithTextRecordId);
    assertThat(((Number) otherWithTextRow.get("focus_score")).intValue()).isEqualTo(1);
    assertThat(otherWithTextRow.get("other_distraction")).isEqualTo("택배 도착");
    assertThat(otherWithTextRow.get("note")).isEqualTo("중단 후 재정비");
    assertThat(fetchDistractionCodes(otherWithTextRecordId)).containsExactly("OTHER");

    Map<String, Object> otherWithoutTextRow = fetchReflectionRow(otherWithoutTextRecordId);
    assertThat(((Number) otherWithoutTextRow.get("focus_score")).intValue()).isEqualTo(5);
    assertThat(otherWithoutTextRow.get("other_distraction")).isNull();
    assertThat(otherWithoutTextRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(otherWithoutTextRecordId)).containsExactly("OTHER");

    Map<String, Object> textWithoutOtherRow = fetchReflectionRow(textWithoutOtherRecordId);
    assertThat(((Number) textWithoutOtherRow.get("focus_score")).intValue()).isEqualTo(3);
    assertThat(textWithoutOtherRow.get("other_distraction")).isEqualTo("복도 공사 소음");
    assertThat(textWithoutOtherRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(textWithoutOtherRecordId)).containsExactly("NOISE");

    Map<String, Object> minimalRow = fetchReflectionRow(minimalRecordId);
    assertThat(((Number) minimalRow.get("focus_score")).intValue()).isEqualTo(5);
    assertThat(minimalRow.get("other_distraction")).isNull();
    assertThat(minimalRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(minimalRecordId)).isEmpty();
  }

  @Test
  @DisplayName(
      "BE-25-1: note·otherDistraction 500 코드포인트 경계값과 공백만 입력 시 null 정규화 및 501 코드포인트 거부를 검증한다")
  void enforcesCodePointBoundaryAndBlankNormalizationForOptionalTexts() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(3)
            .truncatedTo(ChronoUnit.SECONDS);

    String maxCodePointSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String blankTextSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(30), 15);
    String exceededSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt.plusMinutes(60), 25);

    String maxNote = "🔥".repeat(500);
    String maxOther = "✨".repeat(500);
    Map<String, Object> maxPayload = new HashMap<>();
    maxPayload.put("focusScore", 4);
    maxPayload.put("otherDistraction", maxOther);
    maxPayload.put("note", maxNote);

    Map<String, Object> blankPayload = new HashMap<>();
    blankPayload.put("focusScore", 3);
    blankPayload.put("otherDistraction", "   \t  ");
    blankPayload.put("note", " \n\t  ");

    Map<String, Object> exceededNotePayload = Map.of("focusScore", 4, "note", "🔥".repeat(501));
    Map<String, Object> exceededOtherPayload =
        Map.of("focusScore", 4, "otherDistraction", "a".repeat(501));

    // when
    long maxRecordId = postReflection(accountA, maxCodePointSessionId, maxPayload);
    long blankRecordId = postReflection(accountA, blankTextSessionId, blankPayload);

    mockMvc
        .perform(
            post(REFLECTION_PATH, exceededSessionId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(exceededNotePayload)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            post(REFLECTION_PATH, exceededSessionId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(exceededOtherPayload)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    // then
    Map<String, Object> maxRow = fetchReflectionRow(maxRecordId);
    assertThat(maxRow.get("note")).isEqualTo(maxNote);
    assertThat(maxRow.get("other_distraction")).isEqualTo(maxOther);

    Map<String, Object> blankRow = fetchReflectionRow(blankRecordId);
    assertThat(blankRow.get("note")).isNull();
    assertThat(blankRow.get("other_distraction")).isNull();

    assertThat(countReflectionsBySessionId(exceededSessionId)).isZero();
  }

  @Test
  @DisplayName(
      "BE-25-1: distractions 중복·null 원소와 범위 외 focusScore는 400으로 거부하며 실패 전후 DB와 타 사용자에 영향이 없다")
  void rejectsDuplicateOrNullDistractionsAndOutOfRangeScoreWithoutSideEffects() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    Map<String, Object> sessionRowBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);

    Map<String, Object> duplicateDistractionPayload = new HashMap<>();
    duplicateDistractionPayload.put("focusScore", 4);
    duplicateDistractionPayload.put("distractions", List.of("SMARTPHONE_SNS", "SMARTPHONE_SNS"));

    Map<String, Object> nullDistractionPayload = new HashMap<>();
    nullDistractionPayload.put("focusScore", 4);
    nullDistractionPayload.put("distractions", Arrays.asList("SMARTPHONE_SNS", null));

    Map<String, Object> lowScorePayload = Map.of("focusScore", 0);
    Map<String, Object> highScorePayload = Map.of("focusScore", 6);

    // when
    for (Map<String, Object> invalidPayload :
        List.of(
            duplicateDistractionPayload,
            nullDistractionPayload,
            lowScorePayload,
            highScorePayload)) {
      mockMvc
          .perform(
              post(REFLECTION_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(invalidPayload)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(countReflectionsBySessionId(sessionIdA)).isZero();
    assertThat(countReflectionsBySessionId(controlSessionIdB)).isZero();
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionRowBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
  }

  @Test
  @DisplayName("BE-25-1: 유효성 검증 실패가 발생한 종료 세션에서도 이후 정상 요청으로 회고를 작성할 수 있다")
  void createsReflectionNormallyAfterPriorValidationFailures() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    mockMvc
        .perform(
            post(REFLECTION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\":0}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    // when
    long recordIdAfterFailure =
        postReflection(
            accountA,
            sessionIdA,
            Map.of(
                "focusScore",
                4,
                "distractions",
                List.of("SMARTPHONE_SNS", "FATIGUE"),
                "note",
                "실패 후 정상 작성"));

    // then
    assertThat(recordIdAfterFailure).isPositive();
    assertThat(countReflectionsBySessionId(sessionIdA)).isEqualTo(1);
    assertThat(countReflectionsBySessionId(controlSessionIdB)).isZero();
  }

  @Test
  @DisplayName(
      "BE-25-2: 활성 4상태(FOCUSING·RESTING·PAUSED·AWAITING_EXTENSION) 세션에 회고를 작성하면 409 FOCUS_SESSION_NOT_COMPLETED로 거부한다")
  void rejectsReflectionCreationOnAllFourActiveSessionStates() throws Exception {
    // given
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(1)
            .truncatedTo(ChronoUnit.SECONDS);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    Map<String, Object> payload = new HashMap<>();
    payload.put("focusScore", 4);
    payload.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    payload.put("note", "진행중 회고 시도");
    String requestJson = objectMapper.writeValueAsString(payload);

    List<FocusSessionStatus> activeStatuses =
        List.of(
            FocusSessionStatus.FOCUSING,
            FocusSessionStatus.RESTING,
            FocusSessionStatus.PAUSED,
            FocusSessionStatus.AWAITING_EXTENSION);
    List<TestAccount> accounts = new ArrayList<>();
    List<String> activeSessionIds = new ArrayList<>();
    List<Map<String, Object>> activeRowsBefore = new ArrayList<>();
    for (FocusSessionStatus activeStatus : activeStatuses) {
      TestAccount accountA = createActiveAccount();
      String activeSessionId = createActiveSession(accountA.userId(), activeStatus, baseStartedAt);
      accounts.add(accountA);
      activeSessionIds.add(activeSessionId);
      activeRowsBefore.add(fetchSessionRow(activeSessionId));
    }

    // when
    List<MvcResult> results = new ArrayList<>();
    for (int i = 0; i < activeStatuses.size(); i++) {
      MvcResult result =
          mockMvc
              .perform(
                  post(REFLECTION_PATH, activeSessionIds.get(i))
                      .header(HttpHeaders.AUTHORIZATION, "Bearer " + accounts.get(i).accessToken())
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(requestJson))
              .andExpect(status().isConflict())
              .andExpect(jsonPath("$.success").value(false))
              .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_NOT_COMPLETED"))
              .andExpect(jsonPath("$.meta.requestId").exists())
              .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
              .andReturn();
      results.add(result);
    }

    // then
    assertThat(results).hasSize(activeStatuses.size());
    for (int i = 0; i < activeSessionIds.size(); i++) {
      String activeSessionId = activeSessionIds.get(i);
      assertThat(countReflectionsBySessionId(activeSessionId)).isZero();
      assertThat(countDistractionsBySessionId(activeSessionId)).isZero();
      assertThat(fetchSessionRow(activeSessionId)).isEqualTo(activeRowsBefore.get(i));
    }
    assertThat(countReflectionsBySessionId(controlSessionIdB)).isZero();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-25-2: 이미 회고가 존재하는 종료 세션(COMPLETED·STOPPED)에 중복 작성하면 409 FOCUS_RECORD_ALREADY_EXISTS로 거부하고 기존 회고를 유지한다")
  void rejectsDuplicateReflectionOnEndedSessionsAndPreservesOriginalData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String completedSessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String stoppedSessionIdA =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(40), 15);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    Map<String, Object> originalPayload = new HashMap<>();
    originalPayload.put("focusScore", 4);
    originalPayload.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    originalPayload.put("note", "최초 회고");

    long completedRecordId = postReflection(accountA, completedSessionIdA, originalPayload);
    long stoppedRecordId = postReflection(accountA, stoppedSessionIdA, originalPayload);
    long controlRecordIdB = postReflection(accountB, controlSessionIdB, originalPayload);

    Map<String, Object> completedReflectionBefore = fetchReflectionRow(completedRecordId);
    Map<String, Object> stoppedReflectionBefore = fetchReflectionRow(stoppedRecordId);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Map<String, Object> completedSessionBefore = fetchSessionRow(completedSessionIdA);
    Map<String, Object> stoppedSessionBefore = fetchSessionRow(stoppedSessionIdA);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    Map<String, Object> duplicatePayload = new HashMap<>();
    duplicatePayload.put("focusScore", 1);
    duplicatePayload.put("distractions", List.of("NOISE", "OTHER"));
    duplicatePayload.put("otherDistraction", "중복 시도");
    duplicatePayload.put("note", "덮어쓰기 시도");
    String duplicateJson = objectMapper.writeValueAsString(duplicatePayload);

    // when
    for (String sessionId : List.of(completedSessionIdA, stoppedSessionIdA)) {
      mockMvc
          .perform(
              post(REFLECTION_PATH, sessionId)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(duplicateJson))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("FOCUS_RECORD_ALREADY_EXISTS"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    // then
    assertThat(countReflectionsBySessionId(completedSessionIdA)).isEqualTo(1);
    assertThat(countReflectionsBySessionId(stoppedSessionIdA)).isEqualTo(1);
    assertThat(fetchReflectionRow(completedRecordId)).isEqualTo(completedReflectionBefore);
    assertThat(fetchReflectionRow(stoppedRecordId)).isEqualTo(stoppedReflectionBefore);
    assertThat(fetchDistractionCodes(completedRecordId))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(fetchDistractionCodes(stoppedRecordId))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(fetchSessionRow(completedSessionIdA)).isEqualTo(completedSessionBefore);
    assertThat(fetchSessionRow(stoppedSessionIdA)).isEqualTo(stoppedSessionBefore);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-25-2: 동일 종료 세션에 동시에 회고 작성을 요청하면 1건만 성공하고 나머지는 409 FOCUS_RECORD_ALREADY_EXISTS로 거부되며 부분 방해요소 행이 남지 않는다")
  void allowsSingleReflectionOnConcurrentCreateRequestsWithoutPartialRows() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    Map<String, Object> sessionRowBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    List<ConcurrentCreateSpec> specs =
        List.of(
            new ConcurrentCreateSpec(4, List.of("SMARTPHONE_SNS", "FATIGUE"), "동시요청-0"),
            new ConcurrentCreateSpec(3, List.of("NOISE"), "동시요청-1"),
            new ConcurrentCreateSpec(5, List.of("DISTRACTING_THOUGHTS", "OTHER"), "동시요청-2"),
            new ConcurrentCreateSpec(2, List.of("OTHERS_INTERRUPTION"), "동시요청-3"));

    ExecutorService executor = Executors.newFixedThreadPool(specs.size());
    CountDownLatch ready = new CountDownLatch(specs.size());
    CountDownLatch start = new CountDownLatch(1);
    List<Future<HttpOutcome>> futures = new ArrayList<>();

    // when
    try {
      for (ConcurrentCreateSpec spec : specs) {
        String requestJson =
            objectMapper.writeValueAsString(
                Map.of(
                    "focusScore",
                    spec.focusScore(),
                    "distractions",
                    spec.distractions(),
                    "note",
                    spec.note()));
        Callable<HttpOutcome> task =
            () -> {
              ready.countDown();
              assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
              MvcResult result =
                  mockMvc
                      .perform(
                          post(REFLECTION_PATH, sessionIdA)
                              .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                              .contentType(MediaType.APPLICATION_JSON)
                              .content(requestJson))
                      .andReturn();
              int httpStatus = result.getResponse().getStatus();
              JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
              String errorCode = body.path("error").path("code").asText("");
              long recordId = body.path("data").path("recordId").asLong(0L);
              return new HttpOutcome(httpStatus, errorCode, recordId);
            };
        futures.add(executor.submit(task));
      }

      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      List<HttpOutcome> outcomes = new ArrayList<>();
      for (Future<HttpOutcome> future : futures) {
        outcomes.add(future.get(30, TimeUnit.SECONDS));
      }

      // then
      List<HttpOutcome> successes =
          outcomes.stream().filter(outcome -> outcome.status() == 200).toList();
      List<HttpOutcome> conflicts =
          outcomes.stream().filter(outcome -> outcome.status() == 409).toList();

      assertThat(successes).hasSize(1);
      assertThat(conflicts).hasSize(specs.size() - 1);
      assertThat(conflicts)
          .extracting(HttpOutcome::errorCode)
          .containsOnly("FOCUS_RECORD_ALREADY_EXISTS");

      long winningRecordId = successes.get(0).recordId();
      assertThat(winningRecordId).isPositive();
      assertThat(countReflectionsBySessionId(sessionIdA)).isEqualTo(1);

      Map<String, Object> savedRow = fetchReflectionRow(winningRecordId);
      String winningNote = (String) savedRow.get("note");
      ConcurrentCreateSpec winningSpec =
          specs.stream().filter(spec -> spec.note().equals(winningNote)).findFirst().orElseThrow();
      assertThat(((Number) savedRow.get("focus_score")).intValue())
          .isEqualTo(winningSpec.focusScore());
      assertThat(fetchDistractionCodes(winningRecordId))
          .containsExactlyInAnyOrderElementsOf(winningSpec.distractions());
      assertThat(countDistractionsBySessionId(sessionIdA))
          .isEqualTo(winningSpec.distractions().size());

      assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionRowBeforeA);
      assertThat(countReflectionsBySessionId(controlSessionIdB)).isZero();
      assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
          .isEqualTo(outboxCountBefore);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName("BE-26-1: 본인 집중 회고를 수정하면 data 없이 200을 반환하고 생략 필드는 유지하며 세션·구간·타 사용자 데이터는 변경하지 않는다")
  void updatesOwnReflectionPreservingOmittedFieldsAndSessionData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    Map<String, Object> initialPayload = new HashMap<>();
    initialPayload.put("focusScore", 3);
    initialPayload.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    initialPayload.put("otherDistraction", "기존 기타 방해");
    initialPayload.put("note", "초기 회고");
    long recordIdA = postReflection(accountA, sessionIdA, initialPayload);
    long controlRecordIdB = postReflection(accountB, controlSessionIdB, initialPayload);

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    JsonNode sessionDetailBeforeA = fetchSessionDetail(accountA, sessionIdA);
    Map<String, Object> sessionRowBeforeA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundsBeforeA = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    Map<String, Object> patchPayload = new HashMap<>();
    patchPayload.put("focusScore", 5);
    patchPayload.put("distractions", List.of("NOISE"));
    patchPayload.put("note", "수정");

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(patchPayload)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    mockMvc
        .perform(
            get(RECORD_DETAIL_PATH, recordIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.focusScore").value(5))
        .andExpect(jsonPath("$.data.distractions.length()").value(1))
        .andExpect(jsonPath("$.data.distractions[0]").value("NOISE"))
        .andExpect(jsonPath("$.data.otherDistraction").value("기존 기타 방해"))
        .andExpect(jsonPath("$.data.note").value("수정"));

    Map<String, Object> reflectionAfterA = fetchReflectionRow(recordIdA);
    assertThat(((Number) reflectionAfterA.get("focus_score")).intValue()).isEqualTo(5);
    assertThat(reflectionAfterA.get("other_distraction")).isEqualTo("기존 기타 방해");
    assertThat(reflectionAfterA.get("note")).isEqualTo("수정");
    assertThat(reflectionAfterA.get("updated_at"))
        .isNotEqualTo(reflectionBeforeA.get("updated_at"));
    assertThat(fetchDistractionCodes(recordIdA)).containsExactly("NOISE");

    assertThat(fetchSessionDetail(accountA, sessionIdA).path("data"))
        .isEqualTo(sessionDetailBeforeA.path("data"));
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionRowBeforeA);
    assertThat(fetchRoundRows(sessionIdA)).isEqualTo(roundsBeforeA);
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(fetchDistractionCodes(controlRecordIdB))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-26-1: distractions null 또는 빈 배열로 수정하면 방해요소만 초기화되고 생략한 필드는 유지된다")
  void resetsDistractionsWithNullOrEmptyArrayWhilePreservingOmittedFields() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(3)
            .truncatedTo(ChronoUnit.SECONDS);

    String emptyArraySessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String nullResetSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(30), 15);

    Map<String, Object> initialPayload = new HashMap<>();
    initialPayload.put("focusScore", 4);
    initialPayload.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    initialPayload.put("otherDistraction", "초기 기타");
    initialPayload.put("note", "초기 메모");

    long emptyArrayRecordId = postReflection(accountA, emptyArraySessionId, initialPayload);
    long nullResetRecordId = postReflection(accountA, nullResetSessionId, initialPayload);

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, emptyArrayRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"distractions\":[]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, nullResetRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"distractions\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    // then
    Map<String, Object> emptyArrayRow = fetchReflectionRow(emptyArrayRecordId);
    assertThat(((Number) emptyArrayRow.get("focus_score")).intValue()).isEqualTo(4);
    assertThat(emptyArrayRow.get("other_distraction")).isEqualTo("초기 기타");
    assertThat(emptyArrayRow.get("note")).isEqualTo("초기 메모");
    assertThat(fetchDistractionCodes(emptyArrayRecordId)).isEmpty();

    Map<String, Object> nullResetRow = fetchReflectionRow(nullResetRecordId);
    assertThat(((Number) nullResetRow.get("focus_score")).intValue()).isEqualTo(4);
    assertThat(nullResetRow.get("other_distraction")).isEqualTo("초기 기타");
    assertThat(nullResetRow.get("note")).isEqualTo("초기 메모");
    assertThat(fetchDistractionCodes(nullResetRecordId)).isEmpty();
  }

  @Test
  @DisplayName("BE-26-1: note와 otherDistraction을 null 또는 공백으로 수정하면 null로 초기화된다")
  void normalizesBlankAndNullTextFieldsToNullOnUpdate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(3)
            .truncatedTo(ChronoUnit.SECONDS);

    String nullResetSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String blankResetSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(30), 15);

    Map<String, Object> initialPayload = new HashMap<>();
    initialPayload.put("focusScore", 4);
    initialPayload.put("distractions", List.of("SMARTPHONE_SNS"));
    initialPayload.put("otherDistraction", "초기 기타");
    initialPayload.put("note", "초기 메모");

    long nullResetRecordId = postReflection(accountA, nullResetSessionId, initialPayload);
    long blankResetRecordId = postReflection(accountA, blankResetSessionId, initialPayload);

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, nullResetRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"otherDistraction\":null,\"note\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, blankResetRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("otherDistraction", "   \t ", "note", " \n  "))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    // then
    Map<String, Object> nullResetRow = fetchReflectionRow(nullResetRecordId);
    assertThat(nullResetRow.get("other_distraction")).isNull();
    assertThat(nullResetRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(nullResetRecordId)).containsExactly("SMARTPHONE_SNS");

    Map<String, Object> blankResetRow = fetchReflectionRow(blankResetRecordId);
    assertThat(blankResetRow.get("other_distraction")).isNull();
    assertThat(blankResetRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(blankResetRecordId)).containsExactly("SMARTPHONE_SNS");
  }

  @Test
  @DisplayName("BE-26-1: 수정 시 note와 otherDistraction은 500 코드포인트까지 저장되고 501 코드포인트는 400으로 거부된다")
  void enforces500CodePointLimitOnUpdate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);
    String sessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long recordId = postReflection(accountA, sessionId, Map.of("focusScore", 4, "note", "초기 메모"));

    String maxNote = "🔥".repeat(500);
    String maxOther = "✨".repeat(500);

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("otherDistraction", maxOther, "note", maxNote))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("note", "🔥".repeat(501)))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("otherDistraction", "a".repeat(501)))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    // then
    Map<String, Object> maxRow = fetchReflectionRow(recordId);
    assertThat(maxRow.get("other_distraction")).isEqualTo(maxOther);
    assertThat(maxRow.get("note")).isEqualTo(maxNote);
  }

  @Test
  @DisplayName(
      "BE-26-1: 빈 객체·focusScore null·distractions 중복 및 null 원소 수정 요청은 400으로 거부하고 기존 데이터를 유지한다")
  void rejectsInvalidUpdatePayloadsAndPreservesExistingReflection() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    Map<String, Object> initialPayload = new HashMap<>();
    initialPayload.put("focusScore", 4);
    initialPayload.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    initialPayload.put("otherDistraction", "초기 기타");
    initialPayload.put("note", "초기 회고");
    long recordIdA = postReflection(accountA, sessionIdA, initialPayload);
    long controlRecordIdB = postReflection(accountB, controlSessionIdB, initialPayload);

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);

    List<String> invalidBodies =
        List.of(
            "{}",
            "{\"focusScore\":null}",
            "{\"distractions\":[\"NOISE\",\"NOISE\"]}",
            "{\"distractions\":[\"NOISE\",null]}");

    // when
    for (String invalidBody : invalidBodies) {
      mockMvc
          .perform(
              patch(UPDATE_REFLECTION_PATH, recordIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalidBody))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(fetchReflectionRow(recordIdA)).isEqualTo(reflectionBeforeA);
    assertThat(fetchDistractionCodes(recordIdA))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
  }

  @Test
  @DisplayName(
      "BE-26-1: stale updated_at 기준 조건부 수정이 실패하면 409 FOCUS_RECORD_UPDATE_CONFLICT를 반환하고 최신 데이터를 유지한다")
  void throwsConflictWhenUpdatingWithStaleUpdatedAt() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);
    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long recordIdA =
        postReflection(
            accountA,
            sessionIdA,
            Map.of("focusScore", 3, "distractions", List.of("SMARTPHONE_SNS"), "note", "초기 회고"));

    FocusReflectionUpdateTarget staleTarget =
        retrospectiveCommandService.getReflectionForUpdate(recordIdA);

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "focusScore",
                            5,
                            "distractions",
                            List.of("NOISE"),
                            "note",
                            "선행 수정 완료"))))
        .andExpect(status().isOk());

    Map<String, Object> latestRowBeforeStaleAttempt = fetchReflectionRow(recordIdA);

    UpdateFocusReflectionCommand staleCommand =
        new UpdateFocusReflectionCommand(
            accountA.userId(),
            recordIdA,
            1,
            List.of(FocusDistractionCode.FATIGUE),
            "충돌 시도",
            "stale 수정 시도",
            Set.of(
                UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
                UpdateFocusReflectionCommand.Field.DISTRACTIONS,
                UpdateFocusReflectionCommand.Field.OTHER_DISTRACTION,
                UpdateFocusReflectionCommand.Field.NOTE));

    // when
    Throwable thrown =
        catchThrowable(
            () -> retrospectiveCommandService.updateReflection(staleCommand, staleTarget));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_CONFLICT));
    assertThat(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_CONFLICT.httpStatus()).isEqualTo(409);
    assertThat(fetchReflectionRow(recordIdA)).isEqualTo(latestRowBeforeStaleAttempt);
    assertThat(fetchDistractionCodes(recordIdA)).containsExactly("NOISE");
  }

  @Test
  @DisplayName(
      "BE-26-2: A 계정이 B 소유 회고를 수정 요청하면 403 FOCUS_RECORD_UPDATE_FORBIDDEN으로 거부하고 B의 회고·방해요소·세션·통계를 유지한다")
  void rejectsUpdatingOtherUsersReflectionAndPreservesTargetData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);
    LocalDate targetKstDate =
        baseStartedAt.atZone(ZoneOffset.UTC).withZoneSameInstant(KST_ZONE).toLocalDate();

    String controlSessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 20);
    String sessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long controlRecordIdA =
        postReflection(
            accountA,
            controlSessionIdA,
            Map.of("focusScore", 5, "distractions", List.of("NOISE"), "note", "A 대조군 회고"));

    Map<String, Object> originalPayloadB = new HashMap<>();
    originalPayloadB.put("focusScore", 4);
    originalPayloadB.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    originalPayloadB.put("otherDistraction", "B 기타");
    originalPayloadB.put("note", "B 원본 회고");
    long recordIdB = postReflection(accountB, sessionIdB, originalPayloadB);

    JsonNode reflectionDetailBeforeB = fetchReflectionDetail(accountB, recordIdB);
    JsonNode sessionDetailBeforeB = fetchSessionDetail(accountB, sessionIdB);
    JsonNode statisticsBeforeB = fetchFocusStatistics(accountB, targetKstDate);
    Map<String, Object> reflectionRowBeforeB = fetchReflectionRow(recordIdB);
    Map<String, Object> sessionRowBeforeB = fetchSessionRow(sessionIdB);
    List<Map<String, Object>> roundsBeforeB = fetchRoundRows(sessionIdB);
    List<Map<String, Object>> intervalsBeforeB = fetchIntervalRows(sessionIdB);
    Map<String, Object> controlReflectionBeforeA = fetchReflectionRow(controlRecordIdA);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    Map<String, Object> unauthorizedPatchPayload = new HashMap<>();
    unauthorizedPatchPayload.put("focusScore", 1);
    unauthorizedPatchPayload.put("distractions", List.of("OTHER"));
    unauthorizedPatchPayload.put("otherDistraction", "탈취 시도");
    unauthorizedPatchPayload.put("note", "타인 수정 시도");

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(unauthorizedPatchPayload)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_RECORD_UPDATE_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    assertThat(fetchReflectionDetail(accountB, recordIdB).path("data"))
        .isEqualTo(reflectionDetailBeforeB.path("data"));
    assertThat(fetchSessionDetail(accountB, sessionIdB).path("data"))
        .isEqualTo(sessionDetailBeforeB.path("data"));
    assertThat(fetchFocusStatistics(accountB, targetKstDate).path("data"))
        .isEqualTo(statisticsBeforeB.path("data"));
    assertThat(fetchReflectionRow(recordIdB)).isEqualTo(reflectionRowBeforeB);
    assertThat(fetchDistractionCodes(recordIdB))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(sessionRowBeforeB);
    assertThat(fetchRoundRows(sessionIdB)).isEqualTo(roundsBeforeB);
    assertThat(fetchIntervalRows(sessionIdB)).isEqualTo(intervalsBeforeB);
    assertThat(fetchReflectionRow(controlRecordIdA)).isEqualTo(controlReflectionBeforeA);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-26-2: 존재하지 않는 recordId로 회고 수정을 요청하면 404 FOCUS_RECORD_NOT_FOUND로 거부하고 기존 데이터에 영향이 없다")
  void rejectsUpdatingNonExistentReflectionWithNotFound() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String sessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long recordIdA =
        postReflection(accountA, sessionIdA, Map.of("focusScore", 4, "note", "A 기존 회고"));
    long recordIdB =
        postReflection(accountB, sessionIdB, Map.of("focusScore", 3, "note", "B 기존 회고"));

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> reflectionBeforeB = fetchReflectionRow(recordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);
    long missingRecordId = 999_999_999L;

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, missingRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("focusScore", 5, "note", "미존재 수정"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_RECORD_NOT_FOUND"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    assertThat(fetchReflectionRow(recordIdA)).isEqualTo(reflectionBeforeA);
    assertThat(fetchReflectionRow(recordIdB)).isEqualTo(reflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-27-1: 선택 필드(otherDistraction·note)가 있는 본인 집중 회고 상세 조회 시 DB 원본과 개별 Enum 문자열 배열이 일치한다")
  void getsOwnReflectionDetailWithOptionalFieldsMatchingDatabase() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.STOPPED, baseStartedAt, 15);

    Map<String, Object> payloadA = new HashMap<>();
    payloadA.put("focusScore", 4);
    payloadA.put("distractions", List.of("SMARTPHONE_SNS", "FATIGUE"));
    payloadA.put("otherDistraction", "택배 도착");
    payloadA.put("note", "계획한 내용을 대부분 완료했다.");
    long recordIdA = postReflection(accountA, sessionIdA, payloadA);

    Map<String, Object> controlPayloadB = new HashMap<>();
    controlPayloadB.put("focusScore", 2);
    controlPayloadB.put("distractions", List.of("NOISE"));
    controlPayloadB.put("otherDistraction", "B 기타");
    controlPayloadB.put("note", "B 대조군 회고");
    long controlRecordIdB = postReflection(accountB, controlSessionIdB, controlPayloadB);

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    // when
    MvcResult detailResultA =
        mockMvc
            .perform(
                get(RECORD_DETAIL_PATH, recordIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.focusScore").value(4))
            .andExpect(jsonPath("$.data.distractions").isArray())
            .andExpect(jsonPath("$.data.distractions.length()").value(2))
            .andExpect(jsonPath("$.data.distractions[0]").value("SMARTPHONE_SNS"))
            .andExpect(jsonPath("$.data.distractions[1]").value("FATIGUE"))
            .andExpect(jsonPath("$.data.otherDistraction").value("택배 도착"))
            .andExpect(jsonPath("$.data.note").value("계획한 내용을 대부분 완료했다."))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    // then
    JsonNode dataNodeA =
        objectMapper.readTree(detailResultA.getResponse().getContentAsString()).path("data");
    Map<String, Object> reflectionAfterA = fetchReflectionRow(recordIdA);
    List<String> dbDistractionsA = fetchDistractionCodes(recordIdA);

    assertThat(dataNodeA.path("sessionId").asText()).isEqualTo(reflectionAfterA.get("session_id"));
    assertThat(dataNodeA.path("focusScore").asInt())
        .isEqualTo(((Number) reflectionAfterA.get("focus_score")).intValue());
    assertThat(dataNodeA.path("otherDistraction").asText())
        .isEqualTo(reflectionAfterA.get("other_distraction"));
    assertThat(dataNodeA.path("note").asText()).isEqualTo(reflectionAfterA.get("note"));
    assertThat(dataNodeA.path("distractions").get(0).isTextual()).isTrue();
    assertThat(dataNodeA.path("distractions").get(1).isTextual()).isTrue();
    assertThat(dbDistractionsA).containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");

    assertThat(reflectionAfterA).isEqualTo(reflectionBeforeA);
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);

    mockMvc
        .perform(
            get(RECORD_DETAIL_PATH, controlRecordIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.sessionId").value(controlSessionIdB))
        .andExpect(jsonPath("$.data.focusScore").value(2))
        .andExpect(jsonPath("$.data.distractions.length()").value(1))
        .andExpect(jsonPath("$.data.distractions[0]").value("NOISE"))
        .andExpect(jsonPath("$.data.otherDistraction").value("B 기타"))
        .andExpect(jsonPath("$.data.note").value("B 대조군 회고"));
  }

  @Test
  @DisplayName(
      "BE-27-1: 선택 필드(otherDistraction·note)가 없는 본인 집중 회고 상세 조회 시 null 필드와 방해요소 배열이 DB 원본과 일치한다")
  void getsOwnReflectionDetailWithoutOptionalFieldsMatchingDatabase() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(3)
            .truncatedTo(ChronoUnit.SECONDS);

    String twoDistractionSessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt, 15);
    String noDistractionSessionIdA =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt.plusMinutes(30), 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long twoDistractionRecordIdA =
        postReflection(
            accountA,
            twoDistractionSessionIdA,
            Map.of("focusScore", 4, "distractions", List.of("SMARTPHONE_SNS", "FATIGUE")));
    long noDistractionRecordIdA =
        postReflection(accountA, noDistractionSessionIdA, Map.of("focusScore", 4));
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of(
                "focusScore",
                5,
                "distractions",
                List.of("OTHER"),
                "otherDistraction",
                "B 기타",
                "note",
                "B 메모"));

    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    // when
    MvcResult twoDistractionResult =
        mockMvc
            .perform(
                get(RECORD_DETAIL_PATH, twoDistractionRecordIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(twoDistractionSessionIdA))
            .andExpect(jsonPath("$.data.focusScore").value(4))
            .andExpect(jsonPath("$.data.distractions").isArray())
            .andExpect(jsonPath("$.data.distractions.length()").value(2))
            .andExpect(jsonPath("$.data.distractions[0]").value("SMARTPHONE_SNS"))
            .andExpect(jsonPath("$.data.distractions[1]").value("FATIGUE"))
            .andExpect(jsonPath("$.data.otherDistraction").isEmpty())
            .andExpect(jsonPath("$.data.note").isEmpty())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    MvcResult noDistractionResult =
        mockMvc
            .perform(
                get(RECORD_DETAIL_PATH, noDistractionRecordIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(noDistractionSessionIdA))
            .andExpect(jsonPath("$.data.focusScore").value(4))
            .andExpect(jsonPath("$.data.distractions").isArray())
            .andExpect(jsonPath("$.data.distractions.length()").value(0))
            .andExpect(jsonPath("$.data.otherDistraction").isEmpty())
            .andExpect(jsonPath("$.data.note").isEmpty())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    // then
    JsonNode twoDistractionData =
        objectMapper.readTree(twoDistractionResult.getResponse().getContentAsString()).path("data");
    Map<String, Object> twoDistractionRow = fetchReflectionRow(twoDistractionRecordIdA);
    assertThat(twoDistractionData.path("sessionId").asText())
        .isEqualTo(twoDistractionRow.get("session_id"));
    assertThat(twoDistractionData.path("focusScore").asInt())
        .isEqualTo(((Number) twoDistractionRow.get("focus_score")).intValue());
    assertThat(twoDistractionData.path("otherDistraction").isNull()).isTrue();
    assertThat(twoDistractionData.path("note").isNull()).isTrue();
    assertThat(twoDistractionRow.get("other_distraction")).isNull();
    assertThat(twoDistractionRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(twoDistractionRecordIdA))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");

    JsonNode noDistractionData =
        objectMapper.readTree(noDistractionResult.getResponse().getContentAsString()).path("data");
    Map<String, Object> noDistractionRow = fetchReflectionRow(noDistractionRecordIdA);
    assertThat(noDistractionData.path("sessionId").asText())
        .isEqualTo(noDistractionRow.get("session_id"));
    assertThat(noDistractionData.path("otherDistraction").isNull()).isTrue();
    assertThat(noDistractionData.path("note").isNull()).isTrue();
    assertThat(noDistractionRow.get("other_distraction")).isNull();
    assertThat(noDistractionRow.get("note")).isNull();
    assertThat(fetchDistractionCodes(noDistractionRecordIdA)).isEmpty();

    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-27-2: A 계정이 B 소유 집중 회고 상세를 조회하면 403 FOCUS_RECORD_VIEW_FORBIDDEN으로 거부하고 본문과 세션 정보를 노출하지 않는다")
  void rejectsViewingOtherUsersReflectionWithoutLeakingSensitiveData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String controlSessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 20);
    String sessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long controlRecordIdA =
        postReflection(accountA, controlSessionIdA, Map.of("focusScore", 5, "note", "A 대조군 회고"));
    long recordIdB =
        postReflection(
            accountB,
            sessionIdB,
            Map.of(
                "focusScore",
                4,
                "distractions",
                List.of("SMARTPHONE_SNS", "FATIGUE"),
                "otherDistraction",
                "비공개 기타 방해요소",
                "note",
                "비공개 회고 본문"));

    Map<String, Object> reflectionBeforeB = fetchReflectionRow(recordIdB);
    Map<String, Object> sessionBeforeB = fetchSessionRow(sessionIdB);
    Map<String, Object> controlReflectionBeforeA = fetchReflectionRow(controlRecordIdA);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    // when
    MvcResult forbiddenResult =
        mockMvc
            .perform(
                get(RECORD_DETAIL_PATH, recordIdB)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.data").doesNotExist())
            .andExpect(jsonPath("$.error.code").value("FOCUS_RECORD_VIEW_FORBIDDEN"))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    // then
    String responseBody = forbiddenResult.getResponse().getContentAsString();
    assertThat(responseBody)
        .doesNotContain(sessionIdB)
        .doesNotContain("비공개 기타 방해요소")
        .doesNotContain("비공개 회고 본문")
        .doesNotContain("SMARTPHONE_SNS")
        .doesNotContain("FATIGUE");

    assertThat(fetchReflectionRow(recordIdB)).isEqualTo(reflectionBeforeB);
    assertThat(fetchDistractionCodes(recordIdB))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(sessionBeforeB);
    assertThat(fetchReflectionRow(controlRecordIdA)).isEqualTo(controlReflectionBeforeA);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);

    mockMvc
        .perform(
            get(RECORD_DETAIL_PATH, recordIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.sessionId").value(sessionIdB))
        .andExpect(jsonPath("$.data.note").value("비공개 회고 본문"));
  }

  @Test
  @DisplayName("BE-27-2: 0·음수·비숫자·범위 초과 recordId로 상세 조회하면 400 INVALID_RECORD_ID로 거부한다")
  void rejectsViewingReflectionWithInvalidRecordIdFormat() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String sessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long recordIdA =
        postReflection(accountA, sessionIdA, Map.of("focusScore", 4, "note", "A 기존 회고"));
    long recordIdB =
        postReflection(accountB, sessionIdB, Map.of("focusScore", 3, "note", "B 비밀 회고"));

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> reflectionBeforeB = fetchReflectionRow(recordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    List<String> invalidRecordIds = List.of("0", "-1", "abc", "999999999999999999999");

    // when
    for (String invalidRecordId : invalidRecordIds) {
      MvcResult badRequestResult =
          mockMvc
              .perform(
                  get("/api/v1/focus-records/" + invalidRecordId)
                      .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.success").value(false))
              .andExpect(jsonPath("$.data").doesNotExist())
              .andExpect(jsonPath("$.error.code").value("INVALID_RECORD_ID"))
              .andExpect(jsonPath("$.meta.requestId").exists())
              .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
              .andReturn();

      assertThat(badRequestResult.getResponse().getContentAsString())
          .doesNotContain(sessionIdB)
          .doesNotContain("B 비밀 회고");
    }

    // then
    assertThat(fetchReflectionRow(recordIdA)).isEqualTo(reflectionBeforeA);
    assertThat(fetchReflectionRow(recordIdB)).isEqualTo(reflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-27-2: 존재하지 않는 recordId로 상세 조회하면 404 FOCUS_RECORD_NOT_FOUND로 거부하고 기존 데이터에 영향이 없다")
  void rejectsViewingNonExistentReflectionWithNotFound() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String sessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long recordIdA =
        postReflection(accountA, sessionIdA, Map.of("focusScore", 4, "note", "A 기존 회고"));
    long recordIdB =
        postReflection(accountB, sessionIdB, Map.of("focusScore", 3, "note", "B 비밀 회고"));

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> reflectionBeforeB = fetchReflectionRow(recordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);
    long missingRecordId = 999_999_999L;

    // when
    MvcResult notFoundResult =
        mockMvc
            .perform(
                get(RECORD_DETAIL_PATH, missingRecordId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.data").doesNotExist())
            .andExpect(jsonPath("$.error.code").value("FOCUS_RECORD_NOT_FOUND"))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    // then
    assertThat(notFoundResult.getResponse().getContentAsString())
        .doesNotContain(sessionIdB)
        .doesNotContain("B 비밀 회고");
    assertThat(fetchReflectionRow(recordIdA)).isEqualTo(reflectionBeforeA);
    assertThat(fetchReflectionRow(recordIdB)).isEqualTo(reflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-EDGE-37: 회고 생성 시 focusScore 0·6·소수·문자열·null과 distractions 잘못된 문자열·숫자·중복·null 원소를 400으로 거부한다")
  void rejectsInvalidFocusScoreAndDistractionsOnCreate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 4, "distractions", List.of("FATIGUE"), "note", "B 대조군"));

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    List<String> invalidCreateBodies =
        List.of(
            "{\"focusScore\":0}",
            "{\"focusScore\":6}",
            "{\"focusScore\":3.5}",
            "{\"focusScore\":4.0}",
            "{\"focusScore\":\"4\"}",
            "{\"focusScore\":null}",
            "{\"focusScore\":4,\"distractions\":[\"UNKNOWN_CODE\"]}",
            "{\"focusScore\":4,\"distractions\":[\"smartphone_sns\"]}",
            "{\"focusScore\":4,\"distractions\":[\"\"]}",
            "{\"focusScore\":4,\"distractions\":[0]}",
            "{\"focusScore\":4,\"distractions\":[\"0\"]}",
            "{\"focusScore\":4,\"distractions\":[\"NOISE\",\"NOISE\"]}",
            "{\"focusScore\":4,\"distractions\":[\"NOISE\",null]}");

    // when
    for (String invalidBody : invalidCreateBodies) {
      mockMvc
          .perform(
              post(REFLECTION_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalidBody))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(countReflectionsBySessionId(sessionIdA)).isZero();
    assertThat(countDistractionsBySessionId(sessionIdA)).isZero();
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-EDGE-37: 회고 생성 시 focusScore 경계값(1·5)과 전체 6개 허용 Enum을 정상 저장한다")
  void savesBoundaryFocusScoresAndAllAllowedDistractionEnumsOnCreate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(3)
            .truncatedTo(ChronoUnit.SECONDS);

    String minScoreSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String maxScoreSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(30), 15);
    String allEnumSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt.plusMinutes(60), 25);
    Map<String, Object> allEnumSessionBefore = fetchSessionRow(allEnumSessionId);

    List<String> allAllowedEnums =
        List.of(
            "SMARTPHONE_SNS",
            "NOISE",
            "FATIGUE",
            "DISTRACTING_THOUGHTS",
            "OTHERS_INTERRUPTION",
            "OTHER");

    // when
    long minScoreRecordId = postReflection(accountA, minScoreSessionId, Map.of("focusScore", 1));
    long maxScoreRecordId = postReflection(accountA, maxScoreSessionId, Map.of("focusScore", 5));
    long allEnumRecordId =
        postReflection(
            accountA,
            allEnumSessionId,
            Map.of("focusScore", 4, "distractions", allAllowedEnums, "note", "전체 Enum"));

    // then
    assertThat(((Number) fetchReflectionRow(minScoreRecordId).get("focus_score")).intValue())
        .isEqualTo(1);
    assertThat(((Number) fetchReflectionRow(maxScoreRecordId).get("focus_score")).intValue())
        .isEqualTo(5);
    assertThat(fetchDistractionCodes(allEnumRecordId))
        .containsExactlyInAnyOrderElementsOf(allAllowedEnums);
    assertThat(fetchSessionRow(allEnumSessionId)).isEqualTo(allEnumSessionBefore);

    mockMvc
        .perform(
            get(RECORD_DETAIL_PATH, allEnumRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.distractions.length()").value(6));
  }

  @Test
  @DisplayName(
      "BE-EDGE-37: 회고 수정 시 focusScore 0·6·소수·문자열·null과 distractions 잘못된 문자열·숫자·중복·null 원소를 400으로 거부한다")
  void rejectsInvalidFocusScoreAndDistractionsOnUpdate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long recordIdA =
        postReflection(
            accountA,
            sessionIdA,
            Map.of("focusScore", 3, "distractions", List.of("SMARTPHONE_SNS"), "note", "초기"));
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 4, "distractions", List.of("FATIGUE"), "note", "B 대조군"));

    Map<String, Object> reflectionBeforeA = fetchReflectionRow(recordIdA);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    List<String> invalidPatchBodies =
        List.of(
            "{}",
            "{\"focusScore\":0}",
            "{\"focusScore\":6}",
            "{\"focusScore\":3.5}",
            "{\"focusScore\":4.0}",
            "{\"focusScore\":\"4\"}",
            "{\"focusScore\":null}",
            "{\"distractions\":[\"UNKNOWN_CODE\"]}",
            "{\"distractions\":[\"fatigue\"]}",
            "{\"distractions\":[\"\"]}",
            "{\"distractions\":[0]}",
            "{\"distractions\":[\"0\"]}",
            "{\"distractions\":[\"FATIGUE\",\"FATIGUE\"]}",
            "{\"distractions\":[\"FATIGUE\",null]}");

    // when
    for (String invalidBody : invalidPatchBodies) {
      mockMvc
          .perform(
              patch(UPDATE_REFLECTION_PATH, recordIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalidBody))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(fetchReflectionRow(recordIdA)).isEqualTo(reflectionBeforeA);
    assertThat(fetchDistractionCodes(recordIdA)).containsExactly("SMARTPHONE_SNS");
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-EDGE-37: 회고 수정 시 focusScore 경계값(1·5)과 전체 6개 허용 Enum을 정상 반영한다")
  void updatesBoundaryFocusScoresAndAllAllowedDistractionEnumsOnUpdate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long recordIdA =
        postReflection(
            accountA,
            sessionIdA,
            Map.of("focusScore", 3, "distractions", List.of("SMARTPHONE_SNS"), "note", "초기"));
    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);

    List<String> allAllowedEnums =
        List.of(
            "SMARTPHONE_SNS",
            "NOISE",
            "FATIGUE",
            "DISTRACTING_THOUGHTS",
            "OTHERS_INTERRUPTION",
            "OTHER");

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"focusScore\":1}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, recordIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("focusScore", 5, "distractions", allAllowedEnums))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    // then
    assertThat(((Number) fetchReflectionRow(recordIdA).get("focus_score")).intValue()).isEqualTo(5);
    assertThat(fetchDistractionCodes(recordIdA))
        .containsExactlyInAnyOrderElementsOf(allAllowedEnums);
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
  }

  @Test
  @DisplayName("BE-EDGE-37: OTHER 코드와 otherDistraction은 필수 연동 검사 없이 독립 조합으로 저장된다")
  void allowsIndependentOtherCodeAndTextCombinationsWithoutCoupling() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(3)
            .truncatedTo(ChronoUnit.SECONDS);

    String otherOnlyCodeSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String otherTextWithoutCodeSessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt.plusMinutes(30), 25);
    String otherTextOnlySessionId =
        createEndedSession(
            accountA.userId(), FocusSessionStatus.STOPPED, baseStartedAt.plusMinutes(60), 15);

    // when
    long otherOnlyCodeRecordId =
        postReflection(
            accountA,
            otherOnlyCodeSessionId,
            Map.of("focusScore", 3, "distractions", List.of("OTHER")));
    long otherTextWithoutCodeRecordId =
        postReflection(
            accountA,
            otherTextWithoutCodeSessionId,
            Map.of("focusScore", 4, "distractions", List.of("NOISE"), "otherDistraction", "택배 도착"));
    long otherTextOnlyRecordId =
        postReflection(
            accountA,
            otherTextOnlySessionId,
            Map.of("focusScore", 4, "otherDistraction", "단독 기타 문구"));

    // then
    assertThat(fetchDistractionCodes(otherOnlyCodeRecordId)).containsExactly("OTHER");
    assertThat(fetchReflectionRow(otherOnlyCodeRecordId).get("other_distraction")).isNull();
    assertThat(fetchDistractionCodes(otherTextWithoutCodeRecordId)).containsExactly("NOISE");
    assertThat(fetchReflectionRow(otherTextWithoutCodeRecordId).get("other_distraction"))
        .isEqualTo("택배 도착");
    assertThat(fetchDistractionCodes(otherTextOnlyRecordId)).isEmpty();
    assertThat(fetchReflectionRow(otherTextOnlyRecordId).get("other_distraction"))
        .isEqualTo("단독 기타 문구");
  }

  @Test
  @DisplayName("BE-EDGE-37: PATCH 부분 수정 시 생략 필드를 유지하고 null·빈 배열·공백 초기화와 500 코드포인트 경계를 적용한다")
  void appliesPartialPatchResetAnd500CodePointLimitConsistently() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String patchSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    String maxEmoji500 = "🔥".repeat(500);
    String overEmoji501 = "🔥".repeat(501);
    long patchRecordId =
        postReflection(
            accountA,
            patchSessionId,
            Map.of(
                "focusScore",
                4,
                "distractions",
                List.of("SMARTPHONE_SNS", "FATIGUE"),
                "otherDistraction",
                maxEmoji500,
                "note",
                maxEmoji500));
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 4, "distractions", List.of("NOISE"), "note", "B 대조군"));

    Map<String, Object> patchSessionBefore = fetchSessionRow(patchSessionId);
    List<Map<String, Object>> patchRoundsBefore = fetchRoundRows(patchSessionId);
    List<Map<String, Object>> patchIntervalsBefore = fetchIntervalRows(patchSessionId);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    // when
    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, patchRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("note", overEmoji501))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, patchRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("otherDistraction", overEmoji501))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, patchRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"메모만 부분 수정\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").doesNotExist());

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, patchRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"distractions\":null,\"otherDistraction\":\"  \\t  \",\"note\":null}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, patchRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"distractions\":[\"OTHER\"],\"otherDistraction\":\"복원\",\"note\":\"복원\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            patch(UPDATE_REFLECTION_PATH, patchRecordId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"distractions\":[],\"otherDistraction\":null,\"note\":\" \\n \"}"))
        .andExpect(status().isOk());

    // then
    Map<String, Object> finalPatchRow = fetchReflectionRow(patchRecordId);
    assertThat(((Number) finalPatchRow.get("focus_score")).intValue()).isEqualTo(4);
    assertThat(fetchDistractionCodes(patchRecordId)).isEmpty();
    assertThat(finalPatchRow.get("other_distraction")).isNull();
    assertThat(finalPatchRow.get("note")).isNull();

    assertThat(fetchSessionRow(patchSessionId)).isEqualTo(patchSessionBefore);
    assertThat(fetchRoundRows(patchSessionId)).isEqualTo(patchRoundsBefore);
    assertThat(fetchIntervalRows(patchSessionId)).isEqualTo(patchIntervalsBefore);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-EDGE-37: 동일 종료 세션 동시 회고 생성 경합 시 1건만 성공하고 나머지는 409 FOCUS_RECORD_ALREADY_EXISTS로 거부된다")
  void allowsOnlyOneReflectionOnConcurrentCreateConflict() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String concurrentCreateSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 4, "distractions", List.of("FATIGUE"), "note", "B 대조군"));

    Map<String, Object> createSessionBefore = fetchSessionRow(concurrentCreateSessionId);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch createStart = new CountDownLatch(1);
    List<ConcurrentCreateSpec> createSpecs =
        List.of(
            new ConcurrentCreateSpec(4, List.of("SMARTPHONE_SNS"), "동시생성-1"),
            new ConcurrentCreateSpec(2, List.of("NOISE", "FATIGUE"), "동시생성-2"));

    // when
    List<HttpOutcome> createOutcomes = new ArrayList<>();
    try {
      List<Future<HttpOutcome>> futures = new ArrayList<>();
      for (ConcurrentCreateSpec spec : createSpecs) {
        Callable<HttpOutcome> task =
            () -> {
              assertThat(createStart.await(10, TimeUnit.SECONDS)).isTrue();
              MvcResult result =
                  mockMvc
                      .perform(
                          post(REFLECTION_PATH, concurrentCreateSessionId)
                              .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                              .contentType(MediaType.APPLICATION_JSON)
                              .content(
                                  objectMapper.writeValueAsString(
                                      Map.of(
                                          "focusScore",
                                          spec.focusScore(),
                                          "distractions",
                                          spec.distractions(),
                                          "note",
                                          spec.note()))))
                      .andReturn();
              int status = result.getResponse().getStatus();
              JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
              return new HttpOutcome(
                  status,
                  body.path("error").path("code").asText(""),
                  body.path("data").path("recordId").asLong(-1L));
            };
        futures.add(executor.submit(task));
      }
      createStart.countDown();
      for (Future<HttpOutcome> future : futures) {
        createOutcomes.add(future.get(15, TimeUnit.SECONDS));
      }
    } finally {
      executor.shutdownNow();
    }

    // then
    assertThat(createOutcomes.stream().filter(outcome -> outcome.status() == 200).count())
        .isEqualTo(1L);
    assertThat(
            createOutcomes.stream()
                .filter(
                    outcome ->
                        outcome.status() == 409
                            && "FOCUS_RECORD_ALREADY_EXISTS".equals(outcome.errorCode()))
                .count())
        .isEqualTo(1L);
    assertThat(countReflectionsBySessionId(concurrentCreateSessionId)).isEqualTo(1);
    assertThat(fetchSessionRow(concurrentCreateSessionId)).isEqualTo(createSessionBefore);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-EDGE-37: 동일한 updated_at 스냅샷으로 동시에 회고 수정을 실행하면 정확히 1건만 성공하고 1건은 409 FOCUS_RECORD_UPDATE_CONFLICT로 거부된다")
  void rejectsConcurrentUpdateOnSameUpdatedAtSnapshotWithConflict() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long recordIdA =
        postReflection(
            accountA,
            sessionIdA,
            Map.of("focusScore", 3, "distractions", List.of("SMARTPHONE_SNS"), "note", "초기"));
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 4, "distractions", List.of("FATIGUE"), "note", "B 대조군"));

    FocusReflectionUpdateTarget sharedSnapshot =
        retrospectiveCommandService.getReflectionForUpdate(recordIdA);
    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    Set<UpdateFocusReflectionCommand.Field> allFields =
        Set.of(
            UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
            UpdateFocusReflectionCommand.Field.DISTRACTIONS,
            UpdateFocusReflectionCommand.Field.OTHER_DISTRACTION,
            UpdateFocusReflectionCommand.Field.NOTE);
    List<UpdateFocusReflectionCommand> commands =
        List.of(
            new UpdateFocusReflectionCommand(
                accountA.userId(),
                recordIdA,
                2,
                List.of(FocusDistractionCode.NOISE),
                "경합-A",
                "경합-A",
                allFields),
            new UpdateFocusReflectionCommand(
                accountA.userId(),
                recordIdA,
                5,
                List.of(FocusDistractionCode.FATIGUE, FocusDistractionCode.OTHER),
                "경합-B",
                "경합-B",
                allFields));

    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);

    // when
    List<HttpOutcome> outcomes = new ArrayList<>();
    try {
      List<Future<HttpOutcome>> futures = new ArrayList<>();
      for (UpdateFocusReflectionCommand command : commands) {
        Callable<HttpOutcome> task =
            () -> {
              assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
              try {
                retrospectiveCommandService.updateReflection(command, sharedSnapshot);
                return new HttpOutcome(200, "", recordIdA);
              } catch (BusinessException exception) {
                return new HttpOutcome(
                    exception.getErrorCode().httpStatus(), exception.getErrorCode().code(), -1L);
              }
            };
        futures.add(executor.submit(task));
      }
      start.countDown();
      for (Future<HttpOutcome> future : futures) {
        outcomes.add(future.get(15, TimeUnit.SECONDS));
      }
    } finally {
      executor.shutdownNow();
    }

    // then
    assertThat(outcomes.stream().filter(outcome -> outcome.status() == 200).count()).isEqualTo(1L);
    assertThat(
            outcomes.stream()
                .filter(
                    outcome ->
                        outcome.status() == 409
                            && "FOCUS_RECORD_UPDATE_CONFLICT".equals(outcome.errorCode()))
                .count())
        .isEqualTo(1L);

    Map<String, Object> finalRow = fetchReflectionRow(recordIdA);
    List<String> finalDistractions = fetchDistractionCodes(recordIdA);
    if ("경합-A".equals(finalRow.get("note"))) {
      assertThat(((Number) finalRow.get("focus_score")).intValue()).isEqualTo(2);
      assertThat(finalRow.get("other_distraction")).isEqualTo("경합-A");
      assertThat(finalDistractions).containsExactly("NOISE");
    } else {
      assertThat(finalRow.get("note")).isEqualTo("경합-B");
      assertThat(((Number) finalRow.get("focus_score")).intValue()).isEqualTo(5);
      assertThat(finalRow.get("other_distraction")).isEqualTo("경합-B");
      assertThat(finalDistractions).containsExactlyInAnyOrder("FATIGUE", "OTHER");
    }

    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-EDGE-37: 동일 회고에 HTTP PATCH 요청이 동시에 도착해도 회고 필드와 방해요소가 혼합되지 않고 원자 일관성을 유지한다")
  void maintainsAtomicTupleConsistencyUnderConcurrentHttpUpdates() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String sessionIdA =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long patchRecordId =
        postReflection(
            accountA,
            sessionIdA,
            Map.of("focusScore", 3, "distractions", List.of("SMARTPHONE_SNS"), "note", "초기"));
    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch patchStart = new CountDownLatch(1);
    List<ConcurrentCreateSpec> patchSpecs =
        List.of(
            new ConcurrentCreateSpec(2, List.of("NOISE"), "동시수정-A"),
            new ConcurrentCreateSpec(5, List.of("FATIGUE", "OTHER"), "동시수정-B"));

    // when
    List<HttpOutcome> patchOutcomes = new ArrayList<>();
    try {
      List<Future<HttpOutcome>> patchFutures = new ArrayList<>();
      for (ConcurrentCreateSpec spec : patchSpecs) {
        Callable<HttpOutcome> task =
            () -> {
              assertThat(patchStart.await(10, TimeUnit.SECONDS)).isTrue();
              MvcResult result =
                  mockMvc
                      .perform(
                          patch(UPDATE_REFLECTION_PATH, patchRecordId)
                              .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                              .contentType(MediaType.APPLICATION_JSON)
                              .content(
                                  objectMapper.writeValueAsString(
                                      Map.of(
                                          "focusScore",
                                          spec.focusScore(),
                                          "distractions",
                                          spec.distractions(),
                                          "note",
                                          spec.note()))))
                      .andReturn();
              int status = result.getResponse().getStatus();
              JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
              return new HttpOutcome(status, body.path("error").path("code").asText(""), -1L);
            };
        patchFutures.add(executor.submit(task));
      }
      patchStart.countDown();
      for (Future<HttpOutcome> future : patchFutures) {
        patchOutcomes.add(future.get(15, TimeUnit.SECONDS));
      }
    } finally {
      executor.shutdownNow();
    }

    // then
    assertThat(patchOutcomes)
        .allSatisfy(
            outcome ->
                assertThat(
                        outcome.status() == 200
                            || (outcome.status() == 409
                                && "FOCUS_RECORD_UPDATE_CONFLICT".equals(outcome.errorCode())))
                    .isTrue());
    assertThat(patchOutcomes.stream().filter(outcome -> outcome.status() == 200).count())
        .isGreaterThanOrEqualTo(1L);

    Map<String, Object> finalRow = fetchReflectionRow(patchRecordId);
    List<String> finalDistractions = fetchDistractionCodes(patchRecordId);
    if ("동시수정-A".equals(finalRow.get("note"))) {
      assertThat(((Number) finalRow.get("focus_score")).intValue()).isEqualTo(2);
      assertThat(finalDistractions).containsExactly("NOISE");
    } else {
      assertThat(finalRow.get("note")).isEqualTo("동시수정-B");
      assertThat(((Number) finalRow.get("focus_score")).intValue()).isEqualTo(5);
      assertThat(finalDistractions).containsExactlyInAnyOrder("FATIGUE", "OTHER");
    }
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
  }

  @Test
  @DisplayName("BE-EDGE-37: 회고 생성 중 방해요소 저장이 실패하면 회고 본문까지 원자적으로 롤백되고 원본 세션이 유지된다")
  void rollsBackReflectionAtomicallyWhenDistractionInsertFailsOnCreate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String createRollbackSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 5, "distractions", List.of("NOISE"), "note", "B 대조군"));

    Map<String, Object> createSessionBefore = fetchSessionRow(createRollbackSessionId);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    jdbcTemplate.execute(
        "ALTER TABLE reflection_distractions "
            + "ADD CONSTRAINT chk_qa_edge37_fail_create "
            + "CHECK (distraction_code <> 'OTHERS_INTERRUPTION')");

    // when
    try {
      mockMvc
          .perform(
              post(REFLECTION_PATH, createRollbackSessionId)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(
                          Map.of(
                              "focusScore",
                              4,
                              "distractions",
                              List.of("NOISE", "OTHERS_INTERRUPTION"),
                              "otherDistraction",
                              "롤백 대상",
                              "note",
                              "롤백 대상"))))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));
    } finally {
      jdbcTemplate.execute(
          "ALTER TABLE reflection_distractions DROP CHECK chk_qa_edge37_fail_create");
    }

    // then
    assertThat(countReflectionsBySessionId(createRollbackSessionId)).isZero();
    assertThat(countDistractionsBySessionId(createRollbackSessionId)).isZero();
    assertThat(fetchSessionRow(createRollbackSessionId)).isEqualTo(createSessionBefore);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName("BE-EDGE-37: 회고 수정 중 방해요소 저장이 실패하면 본문 수정과 기존 방해요소 삭제가 모두 롤백되고 원본 세션이 유지된다")
  void rollsBackReflectionAndRestoresDistractionsWhenDistractionInsertFailsOnUpdate()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDateTime baseStartedAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
            .minusHours(2)
            .truncatedTo(ChronoUnit.SECONDS);

    String updateRollbackSessionId =
        createEndedSession(accountA.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);
    String controlSessionIdB =
        createEndedSession(accountB.userId(), FocusSessionStatus.COMPLETED, baseStartedAt, 25);

    long updateRollbackRecordId =
        postReflection(
            accountA,
            updateRollbackSessionId,
            Map.of(
                "focusScore",
                4,
                "distractions",
                List.of("SMARTPHONE_SNS", "FATIGUE"),
                "otherDistraction",
                "원본 기타",
                "note",
                "원본 회고"));
    long controlRecordIdB =
        postReflection(
            accountB,
            controlSessionIdB,
            Map.of("focusScore", 5, "distractions", List.of("NOISE"), "note", "B 대조군"));

    Map<String, Object> updateSessionBefore = fetchSessionRow(updateRollbackSessionId);
    List<Map<String, Object>> updateRoundsBefore = fetchRoundRows(updateRollbackSessionId);
    List<Map<String, Object>> updateIntervalsBefore = fetchIntervalRows(updateRollbackSessionId);
    Map<String, Object> reflectionBeforeUpdate = fetchReflectionRow(updateRollbackRecordId);
    Map<String, Object> controlReflectionBeforeB = fetchReflectionRow(controlRecordIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class);

    jdbcTemplate.execute(
        "ALTER TABLE reflection_distractions "
            + "ADD CONSTRAINT chk_qa_edge37_fail_update "
            + "CHECK (distraction_code <> 'OTHERS_INTERRUPTION')");

    // when
    try {
      mockMvc
          .perform(
              patch(UPDATE_REFLECTION_PATH, updateRollbackRecordId)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(
                          Map.of(
                              "focusScore",
                              1,
                              "distractions",
                              List.of("NOISE", "OTHERS_INTERRUPTION"),
                              "otherDistraction",
                              "변경 시도",
                              "note",
                              "변경 시도"))))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));
    } finally {
      jdbcTemplate.execute(
          "ALTER TABLE reflection_distractions DROP CHECK chk_qa_edge37_fail_update");
    }

    // then
    assertThat(fetchReflectionRow(updateRollbackRecordId)).isEqualTo(reflectionBeforeUpdate);
    assertThat(fetchDistractionCodes(updateRollbackRecordId))
        .containsExactlyInAnyOrder("SMARTPHONE_SNS", "FATIGUE");
    assertThat(fetchSessionRow(updateRollbackSessionId)).isEqualTo(updateSessionBefore);
    assertThat(fetchRoundRows(updateRollbackSessionId)).isEqualTo(updateRoundsBefore);
    assertThat(fetchIntervalRows(updateRollbackSessionId)).isEqualTo(updateIntervalsBefore);
    assertThat(fetchReflectionRow(controlRecordIdB)).isEqualTo(controlReflectionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject("SELECT COUNT(*) FROM focus_session_outbox", Integer.class))
        .isEqualTo(outboxCountBefore);
  }

  private long postReflection(
      TestAccount account, String sessionId, Map<String, Object> requestBody) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post(REFLECTION_PATH, sessionId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(requestBody)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.recordId").isNumber())
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsString())
        .path("data")
        .path("recordId")
        .asLong();
  }

  private JsonNode fetchSessionDetail(TestAccount account, String sessionId) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get(FOCUS_SESSION_DETAIL_PATH, sessionId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken()))
            .andExpect(status().isOk())
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode fetchReflectionDetail(TestAccount account, long recordId) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get(RECORD_DETAIL_PATH, recordId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken()))
            .andExpect(status().isOk())
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode fetchFocusStatistics(TestAccount account, LocalDate date) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get(FOCUS_STATISTICS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                    .param("period", "DAY")
                    .param("date", date.toString()))
            .andExpect(status().isOk())
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private String createEndedSession(
      String userId, FocusSessionStatus status, LocalDateTime startedAt, int focusedMinutes) {
    String sessionId = "session_" + UUID.randomUUID().toString().replace("-", "");
    LocalDateTime endedAt = startedAt.plusMinutes(focusedMinutes);

    FocusSession session = new FocusSession(sessionId, userId, null, 1, 1500, 300, startedAt);
    ReflectionTestUtils.setField(session, "status", status);
    ReflectionTestUtils.setField(session, "updatedAt", endedAt);
    ReflectionTestUtils.setField(session, "lastSeenAt", endedAt);
    focusSessionRepository.saveAndFlush(session);

    FocusRound round = new FocusRound(sessionId, 1, 1500, 300, startedAt);
    if (status == FocusSessionStatus.COMPLETED) {
      ReflectionTestUtils.setField(round, "focusCompletedAt", endedAt);
    }
    ReflectionTestUtils.setField(round, "endedAt", endedAt);
    FocusRound savedRound = focusRoundRepository.saveAndFlush(round);

    FocusInterval interval =
        new FocusInterval(savedRound.getId(), FocusIntervalKind.FOCUS, startedAt);
    ReflectionTestUtils.setField(interval, "endedAt", endedAt);
    focusIntervalRepository.saveAndFlush(interval);

    return sessionId;
  }

  private String createActiveSession(
      String userId, FocusSessionStatus status, LocalDateTime startedAt) {
    String sessionId = "session_" + UUID.randomUUID().toString().replace("-", "");
    LocalDateTime currentSeenAt =
        LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);

    FocusSession session = new FocusSession(sessionId, userId, null, 2, 1500, 300, startedAt);
    ReflectionTestUtils.setField(session, "status", status);
    ReflectionTestUtils.setField(session, "updatedAt", currentSeenAt);
    ReflectionTestUtils.setField(session, "lastSeenAt", currentSeenAt);
    focusSessionRepository.saveAndFlush(session);

    FocusRound round = new FocusRound(sessionId, 1, 1500, 300, startedAt);
    if (status == FocusSessionStatus.RESTING || status == FocusSessionStatus.AWAITING_EXTENSION) {
      ReflectionTestUtils.setField(round, "focusCompletedAt", startedAt.plusMinutes(25));
    }
    FocusRound savedRound = focusRoundRepository.saveAndFlush(round);

    if (status == FocusSessionStatus.FOCUSING) {
      FocusInterval interval =
          new FocusInterval(savedRound.getId(), FocusIntervalKind.FOCUS, startedAt);
      focusIntervalRepository.saveAndFlush(interval);
    } else if (status == FocusSessionStatus.PAUSED) {
      FocusInterval focus =
          new FocusInterval(savedRound.getId(), FocusIntervalKind.FOCUS, startedAt);
      ReflectionTestUtils.setField(focus, "endedAt", startedAt.plusMinutes(10));
      focusIntervalRepository.saveAndFlush(focus);
      FocusInterval paused =
          new FocusInterval(savedRound.getId(), FocusIntervalKind.PAUSE, startedAt.plusMinutes(10));
      focusIntervalRepository.saveAndFlush(paused);
    } else if (status == FocusSessionStatus.RESTING) {
      FocusInterval focus =
          new FocusInterval(savedRound.getId(), FocusIntervalKind.FOCUS, startedAt);
      ReflectionTestUtils.setField(focus, "endedAt", startedAt.plusMinutes(25));
      focusIntervalRepository.saveAndFlush(focus);
      FocusInterval resting =
          new FocusInterval(savedRound.getId(), FocusIntervalKind.BREAK, startedAt.plusMinutes(25));
      focusIntervalRepository.saveAndFlush(resting);
    } else if (status == FocusSessionStatus.AWAITING_EXTENSION) {
      FocusInterval focus =
          new FocusInterval(savedRound.getId(), FocusIntervalKind.FOCUS, startedAt);
      ReflectionTestUtils.setField(focus, "endedAt", startedAt.plusMinutes(25));
      focusIntervalRepository.saveAndFlush(focus);
    }

    return sessionId;
  }

  private Map<String, Object> fetchSessionRow(String sessionId) {
    return jdbcTemplate.queryForMap(
        "SELECT session_id, users_id, todo_id, focus_seconds, break_seconds, repeat_count, "
            + "status, started_at, updated_at, last_seen_at, event_version "
            + "FROM focus_sessions WHERE session_id = ?",
        sessionId);
  }

  private List<Map<String, Object>> fetchRoundRows(String sessionId) {
    return jdbcTemplate.queryForList(
        "SELECT round_id, session_id, round_no, planned_focus_seconds, planned_break_seconds, "
            + "started_at, focus_completed_at, ended_at "
            + "FROM focus_rounds WHERE session_id = ? ORDER BY round_no ASC",
        sessionId);
  }

  private List<Map<String, Object>> fetchIntervalRows(String sessionId) {
    return jdbcTemplate.queryForList(
        "SELECT i.interval_id, i.round_id, i.kind, i.started_at, i.ended_at "
            + "FROM focus_intervals i "
            + "JOIN focus_rounds r ON i.round_id = r.round_id "
            + "WHERE r.session_id = ? ORDER BY i.interval_id ASC",
        sessionId);
  }

  private Map<String, Object> fetchReflectionRow(long recordId) {
    return jdbcTemplate.queryForMap(
        "SELECT focus_reflections_id, session_id, focus_score, other_distraction, note, "
            + "created_at, updated_at FROM focus_reflections WHERE focus_reflections_id = ?",
        recordId);
  }

  private List<String> fetchDistractionCodes(long recordId) {
    return jdbcTemplate.queryForList(
        "SELECT distraction_code FROM reflection_distractions WHERE focus_reflections_id = ?",
        String.class,
        recordId);
  }

  private int countReflectionsBySessionId(String sessionId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_reflections WHERE session_id = ?",
            Integer.class,
            sessionId);
    return count == null ? 0 : count;
  }

  private int countDistractionsBySessionId(String sessionId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM reflection_distractions rd "
                + "JOIN focus_reflections fr ON rd.focus_reflections_id = fr.focus_reflections_id "
                + "WHERE fr.session_id = ?",
            Integer.class,
            sessionId);
    return count == null ? 0 : count;
  }

  private TestAccount createActiveAccount() {
    Instant now = clock.instant();
    LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    User user = userRepository.saveAndFlush(new User(nowUtc));
    createdUserIds.add(user.getId());
    jdbcTemplate.update(
        "UPDATE users SET account_status = 'ACTIVE', nickname = ? WHERE users_id = ?",
        "qa_" + user.getId().substring(0, 12),
        user.getId());
    LoginSession session =
        loginSessionRepository.saveAndFlush(
            new LoginSession(user.getId(), nowUtc, nowUtc.plusDays(7)));
    String accessToken =
        accessTokenProvider.issue(user.getId(), session.getId(), now.plusSeconds(3600));
    return new TestAccount(user.getId(), accessToken);
  }

  private record TestAccount(String userId, String accessToken) {}

  private record ConcurrentCreateSpec(int focusScore, List<String> distractions, String note) {}

  private record HttpOutcome(int status, String errorCode, long recordId) {}
}
