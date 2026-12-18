package com.tomo.qa.focus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.focus.entity.FocusInterval;
import com.tomo.focus.entity.FocusIntervalKind;
import com.tomo.focus.entity.FocusRound;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.repository.FocusIntervalRepository;
import com.tomo.focus.repository.FocusRoundRepository;
import com.tomo.focus.repository.FocusSessionOutboxRepository;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.FocusSessionOutboxClaimService;
import com.tomo.focus.service.FocusSessionOutboxClaimService.FocusSessionOutboxClaim;
import com.tomo.focus.service.FocusSessionOutboxDeliveryService;
import com.tomo.focus.service.FocusSessionOutboxPublisher;
import com.tomo.focus.service.FocusSessionOutboxRetryService;
import com.tomo.focus.service.FocusSessionOutboxScheduler;
import com.tomo.focus.service.FocusSessionRecoveryScheduler;
import com.tomo.focus.service.FocusStatusCommandService;
import com.tomo.integration.redis.FocusSessionRedisClient;
import com.tomo.notification.service.NotificationScheduler;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.repository.TodoRepository;
import com.tomo.user.entity.LoginSession;
import com.tomo.user.entity.User;
import com.tomo.user.repository.LoginSessionRepository;
import com.tomo.user.repository.UserRepository;
import com.tomo.user.service.ProfileImageCleanupScheduler;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:mysql:8.4.6:///tomo_focus_timer_qa")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FocusTimerQaIntegrationTest.ClockConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers
@MockitoBean(
    types = {
      RedissonClient.class,
      FocusSessionRecoveryScheduler.class,
      FocusSessionOutboxScheduler.class,
      NotificationScheduler.class,
      ProfileImageCleanupScheduler.class
    })
class FocusTimerQaIntegrationTest {
  private static final String FOCUS_SESSIONS_PATH = "/api/v1/focus-sessions";
  private static final String ACTIVE_SESSION_PATH = "/api/v1/focus-sessions/active";
  private static final String LINK_TODO_PATH = "/api/v1/focus-sessions/{sessionId}/todo";
  private static final String STATUS_PATH = "/api/v1/focus-sessions/{sessionId}/status";
  private static final String EXTENSION_PATH = "/api/v1/focus-sessions/{sessionId}/extension";
  private static final String SESSION_LIST_PATH = "/api/v1/focus-sessions/sessionList";
  private static final String SESSION_DETAIL_PATH =
      "/api/v1/focus-sessions/sessionList/{sessionId}";
  private static final String STATISTICS_PATH = "/api/v1/statistics/focus";
  private static final String NON_STANDARD_LINK_TODO_PATH =
      "/api/v1/focus-sessions/sessionList/{sessionId}/todo";
  private static final String RECOVERY_DEADLINES = "focus:recovery:deadlines";
  private static final String DISCONNECT_DEADLINES = "focus:disconnect:deadlines";
  private static final Instant BASE_NOW = Instant.parse("2026-10-13T01:00:00Z");

  @Container
  @SuppressWarnings("resource")
  private static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private AccessTokenProvider accessTokenProvider;
  @Autowired private UserRepository userRepository;
  @Autowired private LoginSessionRepository loginSessionRepository;
  @Autowired private TodoRepository todoRepository;
  @MockitoSpyBean private FocusSessionRepository focusSessionRepository;
  @MockitoSpyBean private FocusSessionOutboxRepository outboxRepository;
  @Autowired private FocusRoundRepository focusRoundRepository;
  @Autowired private FocusIntervalRepository focusIntervalRepository;
  @Autowired private FocusSessionOutboxClaimService claimService;
  @Autowired private FocusSessionOutboxDeliveryService deliveryService;
  @Autowired private FocusSessionOutboxRetryService retryService;
  @Autowired private FocusStatusCommandService focusStatusCommandService;
  @MockitoSpyBean private FocusSessionOutboxPublisher outboxPublisher;
  @MockitoSpyBean private FocusSessionRedisClient redisClient;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StringRedisTemplate redisTemplate;
  @Autowired private QaClock clock;

  private final List<String> createdUserIds = new ArrayList<>();

  @DynamicPropertySource
  static void redisProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
  }

  @BeforeEach
  void setUp() {
    clock.set(BASE_NOW);
  }

  @AfterEach
  void cleanup() {
    reset(outboxPublisher, redisClient, focusSessionRepository, outboxRepository);
    for (String userId : createdUserIds) {
      List<String> sessionIds =
          jdbcTemplate.queryForList(
              "SELECT session_id FROM focus_sessions WHERE users_id = ?", String.class, userId);
      for (String sessionId : sessionIds) {
        redisTemplate.delete(List.of(hashKey(sessionId), versionKey(sessionId)));
        redisTemplate.opsForZSet().remove(RECOVERY_DEADLINES, sessionId);
        redisTemplate.opsForZSet().remove(DISCONNECT_DEADLINES, sessionId);
      }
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
              + "(SELECT r.round_id FROM focus_rounds r JOIN focus_sessions s "
              + "ON r.session_id = s.session_id WHERE s.users_id = ?)",
          userId);
      jdbcTemplate.update(
          "DELETE FROM focus_rounds WHERE session_id IN "
              + "(SELECT session_id FROM focus_sessions WHERE users_id = ?)",
          userId);
      jdbcTemplate.update("DELETE FROM focus_sessions WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM todos WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM login_sessions WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM users WHERE users_id = ?", userId);
    }
    createdUserIds.clear();
  }

  @Test
  @DisplayName(
      "BE-19-1: 본인 활성 집중 세션에 본인 To-do를 연결하면 동일 세션을 유지하며 접속·version·Outbox를 원자 저장하고 Redis로 수렴한다")
  void linksOwnTodoToOwnActiveSessionAndConvergesOutboxToRedis() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long todoIdA = createTodo(accountA.userId(), "자료구조 2장 학습");
    createTodo(accountB.userId(), "B 대조군 할 일");

    String sessionIdA = startSession(accountA, 25, 5, 4, null);
    String controlSessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundsBeforeA = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant linkInstant = BASE_NOW.plus(Duration.ofSeconds(45));
    clock.set(linkInstant);

    // when
    MvcResult patchResult =
        mockMvc
            .perform(
                patch(LINK_TODO_PATH, sessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("todoId", todoIdA))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.status").value("FOCUSING"))
            .andExpect(jsonPath("$.data.focusMinutes").value(25))
            .andExpect(jsonPath("$.data.breakMinutes").value(5))
            .andExpect(jsonPath("$.data.repeatCount").value(4))
            .andExpect(jsonPath("$.data.startedAt").value("2026-10-13T01:00:00Z"))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    Map<String, Object> sessionImmediatelyAfterPatch = fetchSessionRow(sessionIdA);
    Map<String, Object> pendingOutboxImmediatelyAfterPatch = fetchOutboxRow(sessionIdA, 2L);

    drainOutbox();

    Map<String, Object> completedOutboxAfterDelivery = fetchOutboxRow(sessionIdA, 2L);
    Map<Object, Object> redisHashAfterDelivery =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    String redisVersionAfterDelivery = redisTemplate.opsForValue().get(versionKey(sessionIdA));
    Double recoveryScoreAfterDelivery =
        redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA);
    Double disconnectScoreAfterDelivery =
        redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA);

    MvcResult activeResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
            .andExpect(jsonPath("$.data.session.focusMinutes").value(25))
            .andExpect(jsonPath("$.data.session.breakMinutes").value(5))
            .andExpect(jsonPath("$.data.session.repeatCount").value(4))
            .andExpect(jsonPath("$.data.session.todoId").value(todoIdA))
            .andExpect(jsonPath("$.data.session.todoTitle").value("자료구조 2장 학습"))
            .andExpect(jsonPath("$.data.session.categoryName").value("전공"))
            .andReturn();

    // then
    assertThat(patchResult.getResponse().getStatus()).isEqualTo(200);
    assertThat(activeResult.getResponse().getStatus()).isEqualTo(200);

    long expectedLinkMillis = linkInstant.toEpochMilli();
    assertThat(((Number) sessionImmediatelyAfterPatch.get("todo_id")).longValue())
        .isEqualTo(todoIdA);
    assertThat(((Number) sessionImmediatelyAfterPatch.get("event_version")).longValue())
        .isEqualTo(2L);
    assertThat(toEpochMillis(sessionImmediatelyAfterPatch.get("last_seen_at")))
        .isEqualTo(expectedLinkMillis);
    assertThat(sessionImmediatelyAfterPatch.get("started_at"))
        .isEqualTo(sessionBeforeA.get("started_at"));
    assertThat(sessionImmediatelyAfterPatch.get("status")).isEqualTo("FOCUSING");
    assertThat(fetchRoundRows(sessionIdA)).isEqualTo(roundsBeforeA);
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);

    assertThat(pendingOutboxImmediatelyAfterPatch.get("event_type")).isEqualTo("SYNC_SESSION");
    assertThat(pendingOutboxImmediatelyAfterPatch.get("status")).isEqualTo("PENDING");
    JsonNode outboxPayload =
        objectMapper.readTree(String.valueOf(pendingOutboxImmediatelyAfterPatch.get("payload")));
    assertThat(outboxPayload.path("usersId").asText()).isEqualTo(accountA.userId());
    assertThat(outboxPayload.path("lastSeenAtEpochMillis").asLong()).isEqualTo(expectedLinkMillis);
    assertThat(outboxPayload.path("eventVersion").asText()).isEqualTo("2");

    assertThat(completedOutboxAfterDelivery.get("status")).isEqualTo("COMPLETED");
    assertThat(completedOutboxAfterDelivery.get("processed_at")).isNotNull();

    assertThat(redisVersionAfterDelivery).isEqualTo("2");
    assertThat(redisHashAfterDelivery.get("users_id")).isEqualTo(accountA.userId());
    assertThat(redisHashAfterDelivery.get("last_seen_at"))
        .isEqualTo(Long.toString(expectedLinkMillis));
    assertThat(redisHashAfterDelivery.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(expectedLinkMillis + 300_000L));
    assertThat(redisHashAfterDelivery.get("event_version")).isEqualTo("2");
    assertThat(recoveryScoreAfterDelivery).isEqualTo((double) (expectedLinkMillis + 300_000L));
    assertThat(disconnectScoreAfterDelivery).isEqualTo((double) (expectedLinkMillis + 90_000L));

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName("BE-19-1: sessionList가 삽입된 비표준 To-do 연결 경로는 404를 반환하고 세션·Outbox·타 사용자 데이터를 변경하지 않는다")
  void rejectsNonStandardSessionListTodoLinkPathWithoutModifyingSession() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long todoIdA = createTodo(accountA.userId(), "자료구조 2장 학습");
    String sessionIdA = startSession(accountA, 25, 5, 4, null);
    String controlSessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Integer outboxCountBefore =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_session_outbox WHERE session_id = ?",
            Integer.class,
            sessionIdA);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(30)));

    // when
    mockMvc
        .perform(
            patch(NON_STANDARD_LINK_TODO_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", todoIdA))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM focus_session_outbox WHERE session_id = ?",
                Integer.class,
                sessionIdA))
        .isEqualTo(outboxCountBefore);
  }

  @Test
  @DisplayName(
      "BE-19-2: A 활성 세션에 B 소유 To-do를 연결하면 403 FOCUS_SESSION_TODO_LINK_FORBIDDEN으로 거부하고 접속·Outbox·Redis를 유지한다")
  void rejectsLinkingOtherUsersTodoToOwnActiveSession() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long todoIdB = createTodo(accountB.userId(), "B 소유 할 일");
    String sessionIdA = startSession(accountA, 25, 5, 4, null);
    String controlSessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> redisBeforeA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));
    Integer outboxCountBeforeA = countOutboxRows(sessionIdA);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(45)));

    // when
    mockMvc
        .perform(
            patch(LINK_TODO_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", todoIdB))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_TODO_LINK_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEqualTo(redisBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-19-2: A가 B 소유 활성 세션에 A 소유 To-do를 연결하면 403 FOCUS_SESSION_TODO_LINK_FORBIDDEN으로 거부하고 B의 세션·Redis를 유지한다")
  void rejectsLinkingOwnTodoToOtherUsersActiveSession() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long todoIdA = createTodo(accountA.userId(), "A 소유 할 일");
    String controlSessionIdA = startSession(accountA, 25, 5, 4, null);
    String sessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeB = fetchSessionRow(sessionIdB);
    Map<String, Object> controlSessionBeforeA = fetchSessionRow(controlSessionIdA);
    Map<Object, Object> redisBeforeB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));
    Integer outboxCountBeforeB = countOutboxRows(sessionIdB);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(45)));

    // when
    mockMvc
        .perform(
            patch(LINK_TODO_PATH, sessionIdB)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", todoIdA))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_TODO_LINK_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(sessionBeforeB);
    assertThat(countOutboxRows(sessionIdB)).isEqualTo(outboxCountBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(redisBeforeB);
    assertThat(fetchSessionRow(controlSessionIdA)).isEqualTo(controlSessionBeforeA);
  }

  @Test
  @DisplayName(
      "BE-19-2: 집중 세션 생성 API에서 타 사용자 To-do를 지정하면 연결 API와 구분되는 403 TODO_ACCESS_FORBIDDEN으로 거부한다")
  void rejectsStartingSessionWithOtherUsersTodoUsingDistinctErrorCode() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long todoIdB = createTodo(accountB.userId(), "B 소유 할 일");
    String controlSessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    mockMvc
        .perform(
            post(FOCUS_SESSIONS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "focusMinutes",
                            25,
                            "breakMinutes",
                            5,
                            "repeatCount",
                            4,
                            "todoId",
                            todoIdB))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("TODO_ACCESS_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    assertThat(countSessionsByUserId(accountA.userId())).isZero();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-19-2: 종료된 집중 세션(COMPLETED·STOPPED)에 To-do를 연결하면 409 FOCUS_SESSION_TODO_LINK_CONFLICT로 거부하고 접속·Outbox를 유지한다")
  void rejectsLinkingTodoToTerminalFocusSessions() throws Exception {
    // given
    TestAccount completedAccount = createActiveAccount();
    TestAccount stoppedAccount = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long completedTodoId = createTodo(completedAccount.userId(), "완료 세션용 할 일");
    long stoppedTodoId = createTodo(stoppedAccount.userId(), "중단 세션용 할 일");

    String completedSessionId = startSession(completedAccount, 1, 0, 1, null);
    String stoppedSessionId = startSession(stoppedAccount, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(65)));
    updateSessionStatus(completedAccount, completedSessionId, "COMPLETE");
    updateSessionStatus(stoppedAccount, stoppedSessionId, "STOP");
    drainOutbox();

    Map<String, Object> completedRowBefore = fetchSessionRow(completedSessionId);
    Map<String, Object> stoppedRowBefore = fetchSessionRow(stoppedSessionId);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);
    Integer completedOutboxBefore = countOutboxRows(completedSessionId);
    Integer stoppedOutboxBefore = countOutboxRows(stoppedSessionId);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(110)));

    // when
    mockMvc
        .perform(
            patch(LINK_TODO_PATH, completedSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(completedAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", completedTodoId))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_TODO_LINK_CONFLICT"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    mockMvc
        .perform(
            patch(LINK_TODO_PATH, stoppedSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(stoppedAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", stoppedTodoId))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_TODO_LINK_CONFLICT"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    assertThat(fetchSessionRow(completedSessionId)).isEqualTo(completedRowBefore);
    assertThat(fetchSessionRow(stoppedSessionId)).isEqualTo(stoppedRowBefore);
    assertThat(countOutboxRows(completedSessionId)).isEqualTo(completedOutboxBefore);
    assertThat(countOutboxRows(stoppedSessionId)).isEqualTo(stoppedOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(completedSessionId))).isEmpty();
    assertThat(redisTemplate.opsForHash().entries(hashKey(stoppedSessionId))).isEmpty();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
  }

  @Test
  @DisplayName(
      "BE-19-2: 존재하지 않는 세션은 404 FOCUS_SESSION_NOT_FOUND, 존재하지 않거나 삭제된 To-do는 404 TODO_NOT_FOUND로 거부한다")
  void rejectsLinkingWithMissingSessionOrMissingAndDeletedTodo() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long validTodoIdA = createTodo(accountA.userId(), "A 정상 할 일");
    long deletedTodoIdA = createTodo(accountA.userId(), "A 삭제 할 일");
    jdbcTemplate.update(
        "UPDATE todos SET deleted_at = ? WHERE todo_id = ?",
        LocalDateTime.ofInstant(BASE_NOW, ZoneOffset.UTC),
        deletedTodoIdA);

    String sessionIdA = startSession(accountA, 25, 5, 4, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> redisBeforeA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    Integer outboxCountBeforeA = countOutboxRows(sessionIdA);

    String missingSessionId = "session_00000000000000000000000000000000";
    long missingTodoId = 999_999_999L;
    clock.set(BASE_NOW.plus(Duration.ofSeconds(45)));

    // when
    mockMvc
        .perform(
            patch(LINK_TODO_PATH, missingSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", validTodoIdA))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_NOT_FOUND"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    mockMvc
        .perform(
            patch(LINK_TODO_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", missingTodoId))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    mockMvc
        .perform(
            patch(LINK_TODO_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", deletedTodoIdA))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEqualTo(redisBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
  }

  @Test
  @DisplayName(
      "BE-20-1: todoId 생략으로 집중 세션을 시작하면 FOCUSING·첫 회차·열린 FOCUS 구간 1개와 접속·version·Outbox를 원자 저장하고 Redis로 수렴한다")
  void startsFocusSessionWithoutTodoIdAndConvergesOutboxToRedis() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String controlSessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant t0 = BASE_NOW.plus(Duration.ofSeconds(15));
    clock.set(t0);

    // when
    MvcResult startResult =
        mockMvc
            .perform(
                post(FOCUS_SESSIONS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of("focusMinutes", 25, "breakMinutes", 5, "repeatCount", 4))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").isString())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    String sessionIdA =
        objectMapper
            .readTree(startResult.getResponse().getContentAsString())
            .path("data")
            .path("sessionId")
            .asText();
    Map<String, Object> sessionRowImmediately = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundRowsImmediately = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalRowsImmediately = fetchIntervalRows(sessionIdA);
    Map<String, Object> pendingOutboxImmediately = fetchOutboxRow(sessionIdA, 1L);

    drainOutbox();

    Map<String, Object> completedOutboxAfterDelivery = fetchOutboxRow(sessionIdA, 1L);
    Map<Object, Object> redisHashAfterDelivery =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    String redisVersionAfterDelivery = redisTemplate.opsForValue().get(versionKey(sessionIdA));
    Double recoveryScoreAfterDelivery =
        redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA);
    Double disconnectScoreAfterDelivery =
        redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA);

    // then
    long expectedT0Millis = t0.toEpochMilli();
    assertThat(sessionIdA).startsWith("session_");
    assertThat(sessionRowImmediately.get("users_id")).isEqualTo(accountA.userId());
    assertThat(sessionRowImmediately.get("todo_id")).isNull();
    assertThat(sessionRowImmediately.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) sessionRowImmediately.get("focus_seconds")).intValue()).isEqualTo(1500);
    assertThat(((Number) sessionRowImmediately.get("break_seconds")).intValue()).isEqualTo(300);
    assertThat(((Number) sessionRowImmediately.get("repeat_count")).intValue()).isEqualTo(4);
    assertThat(toEpochMillis(sessionRowImmediately.get("started_at"))).isEqualTo(expectedT0Millis);
    assertThat(toEpochMillis(sessionRowImmediately.get("last_seen_at")))
        .isEqualTo(expectedT0Millis);
    assertThat(((Number) sessionRowImmediately.get("event_version")).longValue()).isEqualTo(1L);

    assertThat(roundRowsImmediately).hasSize(1);
    Map<String, Object> firstRound = roundRowsImmediately.get(0);
    assertThat(((Number) firstRound.get("round_no")).intValue()).isEqualTo(1);
    assertThat(((Number) firstRound.get("planned_focus_seconds")).intValue()).isEqualTo(1500);
    assertThat(((Number) firstRound.get("planned_break_seconds")).intValue()).isEqualTo(300);
    assertThat(toEpochMillis(firstRound.get("started_at"))).isEqualTo(expectedT0Millis);
    assertThat(firstRound.get("focus_completed_at")).isNull();
    assertThat(firstRound.get("ended_at")).isNull();

    assertThat(intervalRowsImmediately).hasSize(1);
    Map<String, Object> firstInterval = intervalRowsImmediately.get(0);
    assertThat(firstInterval.get("kind")).isEqualTo("FOCUS");
    assertThat(toEpochMillis(firstInterval.get("started_at"))).isEqualTo(expectedT0Millis);
    assertThat(firstInterval.get("ended_at")).isNull();

    assertThat(pendingOutboxImmediately.get("event_type")).isEqualTo("SYNC_SESSION");
    assertThat(pendingOutboxImmediately.get("status")).isEqualTo("PENDING");
    JsonNode outboxPayload =
        objectMapper.readTree(String.valueOf(pendingOutboxImmediately.get("payload")));
    assertThat(outboxPayload.path("usersId").asText()).isEqualTo(accountA.userId());
    assertThat(outboxPayload.path("lastSeenAtEpochMillis").asLong()).isEqualTo(expectedT0Millis);
    assertThat(outboxPayload.path("eventVersion").asText()).isEqualTo("1");

    assertThat(completedOutboxAfterDelivery.get("status")).isEqualTo("COMPLETED");
    assertThat(completedOutboxAfterDelivery.get("processed_at")).isNotNull();
    assertThat(redisVersionAfterDelivery).isEqualTo("1");
    assertThat(redisHashAfterDelivery.get("users_id")).isEqualTo(accountA.userId());
    assertThat(redisHashAfterDelivery.get("last_seen_at"))
        .isEqualTo(Long.toString(expectedT0Millis));
    assertThat(redisHashAfterDelivery.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(expectedT0Millis + 300_000L));
    assertThat(redisHashAfterDelivery.get("event_version")).isEqualTo("1");
    assertThat(recoveryScoreAfterDelivery).isEqualTo((double) (expectedT0Millis + 300_000L));
    assertThat(disconnectScoreAfterDelivery).isEqualTo((double) (expectedT0Millis + 90_000L));

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-20-1: 본인 todoId를 포함해 집중 세션을 시작하면 To-do가 연결된 첫 회차·열린 FOCUS 구간과 Outbox를 원자 저장하고 Redis로 수렴한다")
  void startsFocusSessionWithOwnTodoIdAndConvergesOutboxToRedis() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long todoIdA = createTodo(accountA.userId(), "알고리즘 복습");
    String controlSessionIdB = startSession(accountB, 30, 5, 2, null);
    drainOutbox();
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant t0 = BASE_NOW.plus(Duration.ofSeconds(20));
    clock.set(t0);

    // when
    MvcResult startResult =
        mockMvc
            .perform(
                post(FOCUS_SESSIONS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of(
                                "focusMinutes",
                                25,
                                "breakMinutes",
                                5,
                                "repeatCount",
                                4,
                                "todoId",
                                todoIdA))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").isString())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    String sessionIdA =
        objectMapper
            .readTree(startResult.getResponse().getContentAsString())
            .path("data")
            .path("sessionId")
            .asText();
    Map<String, Object> sessionRowImmediately = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundRowsImmediately = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalRowsImmediately = fetchIntervalRows(sessionIdA);
    Map<String, Object> pendingOutboxImmediately = fetchOutboxRow(sessionIdA, 1L);

    drainOutbox();

    Map<String, Object> completedOutboxAfterDelivery = fetchOutboxRow(sessionIdA, 1L);
    Map<Object, Object> redisHashAfterDelivery =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    String redisVersionAfterDelivery = redisTemplate.opsForValue().get(versionKey(sessionIdA));

    // then
    long expectedT0Millis = t0.toEpochMilli();
    assertThat(sessionIdA).startsWith("session_");
    assertThat(sessionRowImmediately.get("users_id")).isEqualTo(accountA.userId());
    assertThat(((Number) sessionRowImmediately.get("todo_id")).longValue()).isEqualTo(todoIdA);
    assertThat(sessionRowImmediately.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) sessionRowImmediately.get("focus_seconds")).intValue()).isEqualTo(1500);
    assertThat(((Number) sessionRowImmediately.get("break_seconds")).intValue()).isEqualTo(300);
    assertThat(((Number) sessionRowImmediately.get("repeat_count")).intValue()).isEqualTo(4);
    assertThat(toEpochMillis(sessionRowImmediately.get("started_at"))).isEqualTo(expectedT0Millis);
    assertThat(toEpochMillis(sessionRowImmediately.get("last_seen_at")))
        .isEqualTo(expectedT0Millis);
    assertThat(((Number) sessionRowImmediately.get("event_version")).longValue()).isEqualTo(1L);

    assertThat(roundRowsImmediately).hasSize(1);
    assertThat(((Number) roundRowsImmediately.get(0).get("round_no")).intValue()).isEqualTo(1);
    assertThat(roundRowsImmediately.get(0).get("focus_completed_at")).isNull();
    assertThat(roundRowsImmediately.get(0).get("ended_at")).isNull();

    assertThat(intervalRowsImmediately).hasSize(1);
    assertThat(intervalRowsImmediately.get(0).get("kind")).isEqualTo("FOCUS");
    assertThat(intervalRowsImmediately.get(0).get("ended_at")).isNull();

    assertThat(pendingOutboxImmediately.get("event_type")).isEqualTo("SYNC_SESSION");
    assertThat(pendingOutboxImmediately.get("status")).isEqualTo("PENDING");
    assertThat(completedOutboxAfterDelivery.get("status")).isEqualTo("COMPLETED");
    assertThat(redisVersionAfterDelivery).isEqualTo("1");
    assertThat(redisHashAfterDelivery.get("users_id")).isEqualTo(accountA.userId());
    assertThat(redisHashAfterDelivery.get("last_seen_at"))
        .isEqualTo(Long.toString(expectedT0Millis));
    assertThat(redisHashAfterDelivery.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(expectedT0Millis + 300_000L));

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-20-2: 활성 4상태(FOCUSING·PAUSED·RESTING·AWAITING_EXTENSION)에서 신규 세션을 생성하면 409 FOCUS_SESSION_ALREADY_ACTIVE로 거부하고 last_seen_at·Outbox·Redis를 유지한다")
  void rejectsDuplicateStartAcrossAllFourActiveStatesWithoutExtendingLastSeenAt() throws Exception {
    // given
    TestAccount focusingAccount = createActiveAccount();
    TestAccount pausedAccount = createActiveAccount();
    TestAccount restingAccount = createActiveAccount();
    TestAccount awaitingAccount = createActiveAccount();
    TestAccount accountB = createActiveAccount();

    String focusingSessionId = startSession(focusingAccount, 25, 5, 2, null);
    String pausedSessionId = startSession(pausedAccount, 25, 5, 2, null);
    String restingSessionId = startSession(restingAccount, 1, 5, 2, null);
    String awaitingSessionId = startSession(awaitingAccount, 1, 0, 1, null);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(10)));
    updateSessionStatus(pausedAccount, pausedSessionId, "PAUSE");

    clock.set(BASE_NOW.plus(Duration.ofSeconds(65)));
    fetchActiveSession(restingAccount);
    fetchActiveSession(awaitingAccount);
    drainOutbox();

    List<TestAccount> activeAccounts =
        List.of(focusingAccount, pausedAccount, restingAccount, awaitingAccount);
    List<String> activeSessionIds =
        List.of(focusingSessionId, pausedSessionId, restingSessionId, awaitingSessionId);
    List<String> expectedStatuses = List.of("FOCUSING", "PAUSED", "RESTING", "AWAITING_EXTENSION");
    List<Map<String, Object>> sessionRowsBefore = new ArrayList<>();
    List<List<Map<String, Object>>> roundsBefore = new ArrayList<>();
    List<List<Map<String, Object>>> intervalsBefore = new ArrayList<>();
    List<Integer> outboxCountsBefore = new ArrayList<>();
    List<Map<Object, Object>> redisHashesBefore = new ArrayList<>();
    for (int i = 0; i < activeSessionIds.size(); i++) {
      String sessionId = activeSessionIds.get(i);
      Map<String, Object> row = fetchSessionRow(sessionId);
      assertThat(row.get("status")).isEqualTo(expectedStatuses.get(i));
      sessionRowsBefore.add(row);
      roundsBefore.add(fetchRoundRows(sessionId));
      intervalsBefore.add(fetchIntervalRows(sessionId));
      outboxCountsBefore.add(countOutboxRows(sessionId));
      redisHashesBefore.add(redisTemplate.opsForHash().entries(hashKey(sessionId)));
    }

    clock.set(BASE_NOW.plus(Duration.ofSeconds(110)));
    String requestBody =
        objectMapper.writeValueAsString(
            Map.of("focusMinutes", 25, "breakMinutes", 5, "repeatCount", 4));

    // when
    for (TestAccount activeAccount : activeAccounts) {
      mockMvc
          .perform(
              post(FOCUS_SESSIONS_PATH)
                  .header(HttpHeaders.AUTHORIZATION, bearer(activeAccount))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(requestBody))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_ALREADY_ACTIVE"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    String independentSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    // then
    for (int i = 0; i < activeSessionIds.size(); i++) {
      String sessionId = activeSessionIds.get(i);
      assertThat(countSessionsByUserId(activeAccounts.get(i).userId())).isEqualTo(1);
      assertThat(fetchSessionRow(sessionId)).isEqualTo(sessionRowsBefore.get(i));
      assertThat(fetchRoundRows(sessionId)).isEqualTo(roundsBefore.get(i));
      assertThat(fetchIntervalRows(sessionId)).isEqualTo(intervalsBefore.get(i));
      assertThat(countOutboxRows(sessionId)).isEqualTo(outboxCountsBefore.get(i));
      assertThat(redisTemplate.opsForHash().entries(hashKey(sessionId)))
          .isEqualTo(redisHashesBefore.get(i));
    }
    assertThat(independentSessionIdB).startsWith("session_");
    assertThat(countSessionsByUserId(accountB.userId())).isEqualTo(1);
    assertThat(fetchSessionRow(independentSessionIdB).get("status")).isEqualTo("FOCUSING");
  }

  @Test
  @DisplayName(
      "BE-20-2: 동일 계정의 두 기기에서 동시에 세션을 생성하면 1건만 성공하고 1건은 409 FOCUS_SESSION_ALREADY_ACTIVE로 거부되며 B는 독립 처리된다")
  void allowsSingleActiveSessionOnConcurrentMultiDeviceStartWhileKeepingOtherUserIndependent()
      throws Exception {
    // given
    TestAccount accountADevice1 = createActiveAccount();
    String device2AccessToken = issueAdditionalDeviceToken(accountADevice1.userId());
    TestAccount accountB = createActiveAccount();

    String requestBody =
        objectMapper.writeValueAsString(
            Map.of("focusMinutes", 25, "breakMinutes", 5, "repeatCount", 4));
    ExecutorService executor = Executors.newFixedThreadPool(3);
    CountDownLatch startLatch = new CountDownLatch(1);

    // when
    List<StartOutcome> outcomesA = new ArrayList<>();
    StartOutcome outcomeB;
    try {
      Future<StartOutcome> device1Future =
          executor.submit(
              concurrentStartTask(startLatch, accountADevice1.accessToken(), requestBody));
      Future<StartOutcome> device2Future =
          executor.submit(concurrentStartTask(startLatch, device2AccessToken, requestBody));
      Future<StartOutcome> accountBFuture =
          executor.submit(concurrentStartTask(startLatch, accountB.accessToken(), requestBody));

      startLatch.countDown();
      outcomesA.add(device1Future.get(15, TimeUnit.SECONDS));
      outcomesA.add(device2Future.get(15, TimeUnit.SECONDS));
      outcomeB = accountBFuture.get(15, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }

    drainOutbox();

    // then
    assertThat(outcomesA.stream().filter(outcome -> outcome.status() == 200).count()).isEqualTo(1L);
    assertThat(
            outcomesA.stream()
                .filter(
                    outcome ->
                        outcome.status() == 409
                            && "FOCUS_SESSION_ALREADY_ACTIVE".equals(outcome.errorCode()))
                .count())
        .isEqualTo(1L);
    assertThat(outcomeB.status()).isEqualTo(200);
    assertThat(outcomeB.sessionId()).startsWith("session_");

    String winningSessionIdA =
        outcomesA.stream()
            .filter(outcome -> outcome.status() == 200)
            .findFirst()
            .orElseThrow()
            .sessionId();
    assertThat(countSessionsByUserId(accountADevice1.userId())).isEqualTo(1);
    assertThat(fetchSessionRow(winningSessionIdA).get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) fetchSessionRow(winningSessionIdA).get("event_version")).longValue())
        .isEqualTo(1L);
    assertThat(fetchRoundRows(winningSessionIdA)).hasSize(1);
    List<Map<String, Object>> intervalsA = fetchIntervalRows(winningSessionIdA);
    assertThat(intervalsA).hasSize(1);
    assertThat(intervalsA.get(0).get("kind")).isEqualTo("FOCUS");
    assertThat(intervalsA.get(0).get("ended_at")).isNull();
    assertThat(countOutboxRows(winningSessionIdA)).isEqualTo(1);
    assertThat(redisTemplate.opsForValue().get(versionKey(winningSessionIdA))).isEqualTo("1");

    assertThat(countSessionsByUserId(accountB.userId())).isEqualTo(1);
    assertThat(fetchSessionRow(outcomeB.sessionId()).get("status")).isEqualTo("FOCUSING");
    assertThat(fetchIntervalRows(outcomeB.sessionId())).hasSize(1);
    assertThat(redisTemplate.opsForValue().get(versionKey(outcomeB.sessionId()))).isEqualTo("1");
  }

  @Test
  @DisplayName(
      "BE-21-1: FOCUSING에서 PAUSE 후 120초간 순공 60초·잔여 1440초가 고정되고 RESUME 시 now+1440초와 비중첩 구간·Outbox·Redis가 일치한다")
  void transitionsFocusingToPausedAndResumesWithFrozenRemainingTimeAndNonOverlappingIntervals()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    Instant t0 = BASE_NOW;
    clock.set(t0);

    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant tPause = t0.plus(Duration.ofSeconds(60));
    Instant tPollMid = tPause.plus(Duration.ofSeconds(60));
    Instant tResume = tPause.plus(Duration.ofSeconds(120));
    Instant tAfterResume = tResume.plus(Duration.ofSeconds(10));

    // when
    clock.set(tPause);
    MvcResult pauseResult =
        mockMvc
            .perform(
                patch(STATUS_PATH, sessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.previousStatus").value("FOCUSING"))
            .andExpect(jsonPath("$.data.status").value("PAUSED"))
            .andExpect(jsonPath("$.data.action").value("PAUSE"))
            .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(1440))
            .andExpect(jsonPath("$.data.phaseEndsAt").isEmpty())
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();
    Map<String, Object> pauseOutboxPending = fetchOutboxRow(sessionIdA, 2L);
    drainOutbox();

    clock.set(tPollMid);
    fetchActiveSession(accountA);
    drainOutbox();

    clock.set(tResume);
    MvcResult pausedActiveResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.session.status").value("PAUSED"))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1440))
            .andExpect(jsonPath("$.data.session.phaseEndsAt").isEmpty())
            .andReturn();
    drainOutbox();

    MvcResult resumeResult =
        mockMvc
            .perform(
                patch(STATUS_PATH, sessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("action", "RESUME"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.previousStatus").value("PAUSED"))
            .andExpect(jsonPath("$.data.status").value("FOCUSING"))
            .andExpect(jsonPath("$.data.action").value("RESUME"))
            .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(1440))
            .andExpect(jsonPath("$.data.phaseEndsAt").value(tResume.plusSeconds(1440).toString()))
            .andReturn();
    Map<String, Object> sessionAfterResume = fetchSessionRow(sessionIdA);
    Map<String, Object> resumeOutboxPending = fetchOutboxRow(sessionIdA, 5L);
    drainOutbox();

    Map<String, Object> resumeOutboxCompleted = fetchOutboxRow(sessionIdA, 5L);
    Map<Object, Object> redisAfterResume = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    String redisVersionAfterResume = redisTemplate.opsForValue().get(versionKey(sessionIdA));
    Double recoveryScoreAfterResume =
        redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA);
    Double disconnectScoreAfterResume =
        redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA);

    clock.set(tAfterResume);
    MvcResult activeAfterResumeResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1430))
            .andExpect(
                jsonPath("$.data.session.phaseEndsAt").value(tResume.plusSeconds(1440).toString()))
            .andReturn();

    // then
    assertThat(pauseResult.getResponse().getStatus()).isEqualTo(200);
    assertThat(pausedActiveResult.getResponse().getStatus()).isEqualTo(200);
    assertThat(resumeResult.getResponse().getStatus()).isEqualTo(200);
    assertThat(activeAfterResumeResult.getResponse().getStatus()).isEqualTo(200);

    assertThat(pauseOutboxPending.get("event_type")).isEqualTo("SYNC_SESSION");
    assertThat(pauseOutboxPending.get("status")).isEqualTo("PENDING");
    assertThat(resumeOutboxPending.get("event_type")).isEqualTo("SYNC_SESSION");
    assertThat(resumeOutboxPending.get("status")).isEqualTo("PENDING");
    assertThat(resumeOutboxCompleted.get("status")).isEqualTo("COMPLETED");

    long expectedResumeMillis = tResume.toEpochMilli();
    assertThat(sessionAfterResume.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) sessionAfterResume.get("event_version")).longValue()).isEqualTo(5L);
    assertThat(toEpochMillis(sessionAfterResume.get("last_seen_at")))
        .isEqualTo(expectedResumeMillis);

    List<Map<String, Object>> intervals = fetchIntervalRows(sessionIdA);
    assertThat(intervals).hasSize(3);
    assertThat(intervals.get(0).get("kind")).isEqualTo("FOCUS");
    assertThat(toEpochMillis(intervals.get(0).get("started_at"))).isEqualTo(t0.toEpochMilli());
    assertThat(toEpochMillis(intervals.get(0).get("ended_at"))).isEqualTo(tPause.toEpochMilli());
    assertThat(
            toEpochMillis(intervals.get(0).get("ended_at"))
                - toEpochMillis(intervals.get(0).get("started_at")))
        .isEqualTo(60_000L);

    assertThat(intervals.get(1).get("kind")).isEqualTo("PAUSE");
    assertThat(toEpochMillis(intervals.get(1).get("started_at"))).isEqualTo(tPause.toEpochMilli());
    assertThat(toEpochMillis(intervals.get(1).get("ended_at"))).isEqualTo(expectedResumeMillis);

    assertThat(intervals.get(2).get("kind")).isEqualTo("FOCUS");
    assertThat(toEpochMillis(intervals.get(2).get("started_at"))).isEqualTo(expectedResumeMillis);
    assertThat(intervals.get(2).get("ended_at")).isNull();

    assertThat(redisVersionAfterResume).isEqualTo("5");
    assertThat(redisAfterResume.get("users_id")).isEqualTo(accountA.userId());
    assertThat(redisAfterResume.get("last_seen_at")).isEqualTo(Long.toString(expectedResumeMillis));
    assertThat(redisAfterResume.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(expectedResumeMillis + 300_000L));
    assertThat(redisAfterResume.get("event_version")).isEqualTo("5");
    assertThat(recoveryScoreAfterResume).isEqualTo((double) (expectedResumeMillis + 300_000L));
    assertThat(disconnectScoreAfterResume).isEqualTo((double) (expectedResumeMillis + 90_000L));

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-21-2: 활성 상태에서 허용되지 않은 action을 요청하면 409 INVALID_FOCUS_SESSION_STATE로 거부하고 last_seen_at·version·Outbox·Redis를 유지한다")
  void rejectsDisallowedStatusActionsInActiveStatesWithoutMutatingSession() throws Exception {
    // given
    TestAccount controlB = createActiveAccount();
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);
    drainOutbox();
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    List<DisallowedTransitionCase> cases =
        List.of(
            new DisallowedTransitionCase("PAUSED", "PAUSE"),
            new DisallowedTransitionCase("FOCUSING", "RESUME"),
            new DisallowedTransitionCase("RESTING", "PAUSE"),
            new DisallowedTransitionCase("RESTING", "RESUME"),
            new DisallowedTransitionCase("AWAITING_EXTENSION", "PAUSE"),
            new DisallowedTransitionCase("AWAITING_EXTENSION", "RESUME"),
            new DisallowedTransitionCase("AWAITING_EXTENSION", "STOP"),
            new DisallowedTransitionCase("FOCUSING", "COMPLETE"),
            new DisallowedTransitionCase("PAUSED", "COMPLETE"),
            new DisallowedTransitionCase("RESTING", "COMPLETE"));

    List<PreparedSessionFixture> fixtures = new ArrayList<>();
    for (DisallowedTransitionCase transitionCase : cases) {
      fixtures.add(prepareActiveStateFixture(transitionCase.initialState()));
    }
    drainOutbox();

    List<Map<String, Object>> rowsBefore = new ArrayList<>();
    List<List<Map<String, Object>>> roundsBefore = new ArrayList<>();
    List<List<Map<String, Object>>> intervalsBefore = new ArrayList<>();
    List<Integer> outboxCountsBefore = new ArrayList<>();
    List<Map<Object, Object>> redisHashesBefore = new ArrayList<>();
    for (PreparedSessionFixture fixture : fixtures) {
      rowsBefore.add(fetchSessionRow(fixture.sessionId()));
      roundsBefore.add(fetchRoundRows(fixture.sessionId()));
      intervalsBefore.add(fetchIntervalRows(fixture.sessionId()));
      outboxCountsBefore.add(countOutboxRows(fixture.sessionId()));
      redisHashesBefore.add(redisTemplate.opsForHash().entries(hashKey(fixture.sessionId())));
    }

    clock.set(clock.instant().plus(Duration.ofSeconds(45)));

    // when
    for (int i = 0; i < cases.size(); i++) {
      PreparedSessionFixture fixture = fixtures.get(i);
      mockMvc
          .perform(
              patch(STATUS_PATH, fixture.sessionId())
                  .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account()))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(Map.of("action", cases.get(i).action()))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    drainOutbox();

    // then
    for (int i = 0; i < fixtures.size(); i++) {
      String sessionId = fixtures.get(i).sessionId();
      assertThat(fetchSessionRow(sessionId)).isEqualTo(rowsBefore.get(i));
      assertThat(fetchRoundRows(sessionId)).isEqualTo(roundsBefore.get(i));
      assertThat(fetchIntervalRows(sessionId)).isEqualTo(intervalsBefore.get(i));
      assertThat(countOutboxRows(sessionId)).isEqualTo(outboxCountsBefore.get(i));
      assertThat(redisTemplate.opsForHash().entries(hashKey(sessionId)))
          .isEqualTo(redisHashesBefore.get(i));
    }
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-21-2: 종료된 세션(COMPLETED·STOPPED)에 모든 상태 변경 action을 요청하면 409 INVALID_FOCUS_SESSION_STATE로 거부한다")
  void rejectsAllStatusActionsOnTerminalSessionsWithoutSideEffects() throws Exception {
    // given
    TestAccount completedAccount = createActiveAccount();
    TestAccount stoppedAccount = createActiveAccount();
    TestAccount controlB = createActiveAccount();

    String completedSessionId = startSession(completedAccount, 1, 0, 1, null);
    String stoppedSessionId = startSession(stoppedAccount, 25, 5, 2, null);
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(65)));
    updateSessionStatus(completedAccount, completedSessionId, "COMPLETE");
    updateSessionStatus(stoppedAccount, stoppedSessionId, "STOP");
    drainOutbox();

    Map<String, Object> completedRowBefore = fetchSessionRow(completedSessionId);
    Map<String, Object> stoppedRowBefore = fetchSessionRow(stoppedSessionId);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);
    int completedOutboxBefore = countOutboxRows(completedSessionId);
    int stoppedOutboxBefore = countOutboxRows(stoppedSessionId);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(110)));
    List<String> allActions = List.of("PAUSE", "RESUME", "STOP", "COMPLETE");

    // when
    for (String action : allActions) {
      mockMvc
          .perform(
              patch(STATUS_PATH, completedSessionId)
                  .header(HttpHeaders.AUTHORIZATION, bearer(completedAccount))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("action", action))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

      mockMvc
          .perform(
              patch(STATUS_PATH, stoppedSessionId)
                  .header(HttpHeaders.AUTHORIZATION, bearer(stoppedAccount))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("action", action))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));
    }

    // then
    assertThat(fetchSessionRow(completedSessionId)).isEqualTo(completedRowBefore);
    assertThat(fetchSessionRow(stoppedSessionId)).isEqualTo(stoppedRowBefore);
    assertThat(countOutboxRows(completedSessionId)).isEqualTo(completedOutboxBefore);
    assertThat(countOutboxRows(stoppedSessionId)).isEqualTo(stoppedOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(completedSessionId))).isEmpty();
    assertThat(redisTemplate.opsForHash().entries(hashKey(stoppedSessionId))).isEmpty();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
  }

  @Test
  @DisplayName("BE-21-2: 자동 전환 시각 직전에는 기존 상태 규칙을, 도래 경계에서는 자동 전환된 단계 규칙을 요청 action보다 우선 적용한다")
  void appliesElapsedPhaseTransitionBeforeValidatingRequestedAction() throws Exception {
    // given
    TestAccount restingBoundaryAccount = createActiveAccount();
    TestAccount awaitingBoundaryAccount = createActiveAccount();

    String restingBoundarySessionId = startSession(restingBoundaryAccount, 1, 5, 2, null);
    String awaitingBoundarySessionId = startSession(awaitingBoundaryAccount, 1, 0, 1, null);
    drainOutbox();

    Map<String, Object> restingRowBefore = fetchSessionRow(restingBoundarySessionId);
    Map<String, Object> awaitingRowBefore = fetchSessionRow(awaitingBoundarySessionId);
    int restingOutboxBefore = countOutboxRows(restingBoundarySessionId);
    int awaitingOutboxBefore = countOutboxRows(awaitingBoundarySessionId);

    // when
    clock.set(BASE_NOW.plus(Duration.ofSeconds(59)));
    mockMvc
        .perform(
            patch(STATUS_PATH, awaitingBoundarySessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(awaitingBoundaryAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "COMPLETE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    clock.set(BASE_NOW.plus(Duration.ofSeconds(60)));
    mockMvc
        .perform(
            patch(STATUS_PATH, restingBoundarySessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(restingBoundaryAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    mockMvc
        .perform(
            patch(STATUS_PATH, awaitingBoundarySessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(awaitingBoundaryAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    Map<String, Object> awaitingRowAfterFailedPause = fetchSessionRow(awaitingBoundarySessionId);
    int awaitingOutboxAfterFailedPause = countOutboxRows(awaitingBoundarySessionId);

    mockMvc
        .perform(
            patch(STATUS_PATH, awaitingBoundarySessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(awaitingBoundaryAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "COMPLETE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.previousStatus").value("AWAITING_EXTENSION"))
        .andExpect(jsonPath("$.data.status").value("COMPLETED"));

    drainOutbox();

    // then
    assertThat(fetchSessionRow(restingBoundarySessionId)).isEqualTo(restingRowBefore);
    assertThat(countOutboxRows(restingBoundarySessionId)).isEqualTo(restingOutboxBefore);
    assertThat(awaitingRowAfterFailedPause).isEqualTo(awaitingRowBefore);
    assertThat(awaitingOutboxAfterFailedPause).isEqualTo(awaitingOutboxBefore);
    assertThat(fetchSessionRow(awaitingBoundarySessionId).get("status")).isEqualTo("COMPLETED");
    assertThat(redisTemplate.opsForHash().entries(hashKey(awaitingBoundarySessionId))).isEmpty();
  }

  @Test
  @DisplayName(
      "BE-21-2: 유효하지 않은 action 문자열·숫자 또는 누락된 요청 본문은 400 INVALID_REQUEST로 거부하고 세션과 Outbox를 유지한다")
  void rejectsInvalidOrMissingStatusActionWithBadRequest() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> redisBeforeA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    int outboxCountBeforeA = countOutboxRows(sessionIdA);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(45)));
    List<String> invalidBodies =
        List.of(
            "{}",
            "{\"action\":null}",
            "{\"action\":\"\"}",
            "{\"action\":\"UNKNOWN\"}",
            "{\"action\":\"pause\"}",
            "{\"action\":0}",
            "{\"action\":\"0\"}");

    // when
    for (String invalidBody : invalidBodies) {
      mockMvc
          .perform(
              patch(STATUS_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalidBody))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEqualTo(redisBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
  }

  @Test
  @DisplayName("BE-22-1: 연장 대기 상태에서 5분 연장 후 종료·재대기·재연장 시 동일 세션·원본 설정·완료 표시·Outbox·Redis가 일치한다")
  void extendsAwaitingSessionRepeatedlyWhilePreservingBaseSettingsAndConvergingRedis()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    Instant t0 = BASE_NOW;
    clock.set(t0);

    String sessionIdA = startSession(accountA, 25, 5, 1, null);
    for (int elapsedSeconds = 200; elapsedSeconds <= 1400; elapsedSeconds += 200) {
      clock.set(t0.plus(Duration.ofSeconds(elapsedSeconds)));
      fetchActiveSession(accountA);
    }
    Instant tBaseComplete = t0.plus(Duration.ofSeconds(1500));
    clock.set(tBaseComplete);
    fetchActiveSession(accountA);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> awaitingSessionBefore = fetchSessionRow(sessionIdA);
    Map<String, Object> awaitingRoundBefore = fetchRoundRows(sessionIdA).get(0);
    long eventVersionBeforeExt1 = ((Number) awaitingSessionBefore.get("event_version")).longValue();
    Object originalFocusCompletedAt = awaitingRoundBefore.get("focus_completed_at");
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    assertThat(awaitingSessionBefore.get("status")).isEqualTo("AWAITING_EXTENSION");
    assertThat(((Number) awaitingRoundBefore.get("planned_focus_seconds")).intValue())
        .isEqualTo(1500);
    assertThat(originalFocusCompletedAt).isNotNull();

    Instant tExt1 = tBaseComplete.plus(Duration.ofSeconds(10));
    Instant tExt1Active = tExt1.plus(Duration.ofSeconds(10));
    Instant tExt1Mid = tExt1.plus(Duration.ofSeconds(150));
    Instant tExt1End = tExt1.plus(Duration.ofSeconds(300));
    Instant tExt2 = tExt1End.plus(Duration.ofSeconds(10));

    // when
    clock.set(tExt1);
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    Map<String, Object> sessionAfterExt1 = fetchSessionRow(sessionIdA);
    Map<String, Object> roundAfterExt1 = fetchRoundRows(sessionIdA).get(0);
    List<Map<String, Object>> intervalsAfterExt1 = fetchIntervalRows(sessionIdA);
    long versionAfterExt1 = eventVersionBeforeExt1 + 1L;
    Map<String, Object> outboxExt1Pending = fetchOutboxRow(sessionIdA, versionAfterExt1);
    drainOutbox();

    Map<String, Object> outboxExt1Completed = fetchOutboxRow(sessionIdA, versionAfterExt1);
    Map<Object, Object> redisAfterExt1 = redisTemplate.opsForHash().entries(hashKey(sessionIdA));

    clock.set(tExt1Active);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.currentCycle").value(1))
        .andExpect(jsonPath("$.data.session.totalCycles").value(1))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(290))
        .andExpect(jsonPath("$.data.session.phaseEndsAt").value(tExt1End.toString()));

    clock.set(tExt1Mid);
    fetchActiveSession(accountA);

    clock.set(tExt1End);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
        .andExpect(jsonPath("$.data.session.phaseEndsAt").isEmpty());
    drainOutbox();

    clock.set(tExt2);
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    Map<String, Object> sessionAfterExt2 = fetchSessionRow(sessionIdA);
    long versionAfterExt2 = ((Number) sessionAfterExt2.get("event_version")).longValue();
    Map<String, Object> outboxExt2Pending = fetchOutboxRow(sessionIdA, versionAfterExt2);
    drainOutbox();

    Map<String, Object> outboxExt2Completed = fetchOutboxRow(sessionIdA, versionAfterExt2);
    Map<Object, Object> redisAfterExt2 = redisTemplate.opsForHash().entries(hashKey(sessionIdA));

    // then
    assertThat(sessionAfterExt1.get("session_id")).isEqualTo(sessionIdA);
    assertThat(sessionAfterExt1.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) sessionAfterExt1.get("focus_seconds")).intValue()).isEqualTo(1500);
    assertThat(((Number) sessionAfterExt1.get("break_seconds")).intValue()).isEqualTo(300);
    assertThat(((Number) sessionAfterExt1.get("repeat_count")).intValue()).isEqualTo(1);
    assertThat(((Number) sessionAfterExt1.get("event_version")).longValue())
        .isEqualTo(versionAfterExt1);
    assertThat(toEpochMillis(sessionAfterExt1.get("last_seen_at"))).isEqualTo(tExt1.toEpochMilli());

    assertThat(((Number) roundAfterExt1.get("planned_focus_seconds")).intValue()).isEqualTo(1800);
    assertThat(roundAfterExt1.get("focus_completed_at")).isEqualTo(originalFocusCompletedAt);
    assertThat(roundAfterExt1.get("ended_at")).isNull();
    assertThat(intervalsAfterExt1).hasSize(2);
    assertThat(intervalsAfterExt1.get(1).get("kind")).isEqualTo("FOCUS");
    assertThat(toEpochMillis(intervalsAfterExt1.get(1).get("started_at")))
        .isEqualTo(tExt1.toEpochMilli());
    assertThat(intervalsAfterExt1.get(1).get("ended_at")).isNull();

    assertThat(outboxExt1Pending.get("event_type")).isEqualTo("SYNC_SESSION");
    assertThat(outboxExt1Pending.get("status")).isEqualTo("PENDING");
    assertThat(outboxExt1Completed.get("status")).isEqualTo("COMPLETED");
    assertThat(redisAfterExt1.get("event_version")).isEqualTo(Long.toString(versionAfterExt1));
    assertThat(redisAfterExt1.get("last_seen_at")).isEqualTo(Long.toString(tExt1.toEpochMilli()));

    assertThat(sessionAfterExt2.get("session_id")).isEqualTo(sessionIdA);
    assertThat(sessionAfterExt2.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) sessionAfterExt2.get("focus_seconds")).intValue()).isEqualTo(1500);
    assertThat(((Number) sessionAfterExt2.get("break_seconds")).intValue()).isEqualTo(300);
    assertThat(((Number) sessionAfterExt2.get("repeat_count")).intValue()).isEqualTo(1);
    assertThat(fetchRoundRows(sessionIdA)).hasSize(1);
    Map<String, Object> roundAfterExt2 = fetchRoundRows(sessionIdA).get(0);
    assertThat(((Number) roundAfterExt2.get("planned_focus_seconds")).intValue()).isEqualTo(2100);
    assertThat(roundAfterExt2.get("focus_completed_at")).isEqualTo(originalFocusCompletedAt);
    assertThat(fetchIntervalRows(sessionIdA)).hasSize(3);

    assertThat(outboxExt2Pending.get("status")).isEqualTo("PENDING");
    assertThat(outboxExt2Completed.get("status")).isEqualTo("COMPLETED");
    assertThat(redisAfterExt2.get("event_version")).isEqualTo(Long.toString(versionAfterExt2));
    assertThat(redisAfterExt2.get("last_seen_at")).isEqualTo(Long.toString(tExt2.toEpochMilli()));

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-22-1: 연장 직후 FOCUSING 중 즉시 중복 연장 요청은 409 FOCUS_SESSION_EXTENSION_CONFLICT로 거부하고 계획 시간과 Outbox를 유지한다")
  void rejectsImmediateDuplicateExtensionWhileFocusingAfterFirstExtension() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    Instant t0 = BASE_NOW;
    clock.set(t0);

    String sessionIdA = startSession(accountA, 25, 5, 1, null);
    for (int elapsedSeconds = 200; elapsedSeconds <= 1400; elapsedSeconds += 200) {
      clock.set(t0.plus(Duration.ofSeconds(elapsedSeconds)));
      fetchActiveSession(accountA);
    }
    Instant tBaseComplete = t0.plus(Duration.ofSeconds(1500));
    clock.set(tBaseComplete);
    fetchActiveSession(accountA);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);

    Instant tExt1 = tBaseComplete.plus(Duration.ofSeconds(10));
    clock.set(tExt1);
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").doesNotExist());
    drainOutbox();

    Map<String, Object> sessionBeforeDuplicate = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundsBeforeDuplicate = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalsBeforeDuplicate = fetchIntervalRows(sessionIdA);
    int outboxCountBeforeDuplicate = countOutboxRows(sessionIdA);
    Map<Object, Object> redisBeforeDuplicate =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);

    clock.set(tExt1.plus(Duration.ofSeconds(10)));

    // when
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeDuplicate);
    assertThat(fetchRoundRows(sessionIdA)).isEqualTo(roundsBeforeDuplicate);
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeDuplicate);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeDuplicate);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)))
        .isEqualTo(redisBeforeDuplicate);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
  }

  @Test
  @DisplayName(
      "BE-22-2: 연장 대기가 아닌 활성 상태(FOCUSING·PAUSED·RESTING)에서 연장 요청 시 409 FOCUS_SESSION_EXTENSION_CONFLICT로 거부하고 상태를 유지한다")
  void rejectsExtensionInNonAwaitingActiveStatesWithoutMutatingSession() throws Exception {
    // given
    TestAccount controlB = createActiveAccount();
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);
    drainOutbox();
    Map<String, Object> controlSessionBeforeB = fetchSessionRow(controlSessionIdB);

    List<String> nonAwaitingStates = List.of("FOCUSING", "PAUSED", "RESTING");
    List<PreparedSessionFixture> fixtures = new ArrayList<>();
    for (String state : nonAwaitingStates) {
      fixtures.add(prepareActiveStateFixture(state));
    }
    drainOutbox();

    List<Map<String, Object>> rowsBefore = new ArrayList<>();
    List<List<Map<String, Object>>> roundsBefore = new ArrayList<>();
    List<List<Map<String, Object>>> intervalsBefore = new ArrayList<>();
    List<Integer> outboxCountsBefore = new ArrayList<>();
    List<Map<Object, Object>> redisBefore = new ArrayList<>();
    for (PreparedSessionFixture fixture : fixtures) {
      rowsBefore.add(fetchSessionRow(fixture.sessionId()));
      roundsBefore.add(fetchRoundRows(fixture.sessionId()));
      intervalsBefore.add(fetchIntervalRows(fixture.sessionId()));
      outboxCountsBefore.add(countOutboxRows(fixture.sessionId()));
      redisBefore.add(redisTemplate.opsForHash().entries(hashKey(fixture.sessionId())));
    }

    clock.set(clock.instant().plus(Duration.ofSeconds(45)));

    // when
    for (PreparedSessionFixture fixture : fixtures) {
      mockMvc
          .perform(
              post(EXTENSION_PATH, fixture.sessionId())
                  .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account()))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    drainOutbox();

    // then
    for (int i = 0; i < fixtures.size(); i++) {
      String sessionId = fixtures.get(i).sessionId();
      assertThat(fetchSessionRow(sessionId)).isEqualTo(rowsBefore.get(i));
      assertThat(fetchRoundRows(sessionId)).isEqualTo(roundsBefore.get(i));
      assertThat(fetchIntervalRows(sessionId)).isEqualTo(intervalsBefore.get(i));
      assertThat(countOutboxRows(sessionId)).isEqualTo(outboxCountsBefore.get(i));
      assertThat(redisTemplate.opsForHash().entries(hashKey(sessionId)))
          .isEqualTo(redisBefore.get(i));
    }
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlSessionBeforeB);
  }

  @Test
  @DisplayName(
      "BE-22-2: 종료된 세션(COMPLETED·STOPPED)은 300초 경과 후에도 연장 요청을 409 FOCUS_SESSION_EXTENSION_CONFLICT로 거부하고 종료 상태를 보존한다")
  void rejectsExtensionOnTerminalSessionsEvenAfterRecoveryWindow() throws Exception {
    // given
    TestAccount completedAccount = createActiveAccount();
    TestAccount stoppedAccount = createActiveAccount();
    TestAccount controlB = createActiveAccount();

    String completedSessionId = startSession(completedAccount, 1, 0, 1, null);
    String stoppedSessionId = startSession(stoppedAccount, 25, 5, 2, null);
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(65)));
    updateSessionStatus(completedAccount, completedSessionId, "COMPLETE");
    updateSessionStatus(stoppedAccount, stoppedSessionId, "STOP");
    drainOutbox();

    Map<String, Object> completedRowBefore = fetchSessionRow(completedSessionId);
    Map<String, Object> stoppedRowBefore = fetchSessionRow(stoppedSessionId);
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);
    int completedOutboxBefore = countOutboxRows(completedSessionId);
    int stoppedOutboxBefore = countOutboxRows(stoppedSessionId);

    clock.set(BASE_NOW.plus(Duration.ofSeconds(420)));

    // when
    mockMvc
        .perform(
            post(EXTENSION_PATH, completedSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(completedAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"));

    mockMvc
        .perform(
            post(EXTENSION_PATH, stoppedSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(stoppedAccount))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"));

    // then
    assertThat(fetchSessionRow(completedSessionId)).isEqualTo(completedRowBefore);
    assertThat(fetchSessionRow(stoppedSessionId)).isEqualTo(stoppedRowBefore);
    assertThat(countOutboxRows(completedSessionId)).isEqualTo(completedOutboxBefore);
    assertThat(countOutboxRows(stoppedSessionId)).isEqualTo(stoppedOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(completedSessionId))).isEmpty();
    assertThat(redisTemplate.opsForHash().entries(hashKey(stoppedSessionId))).isEmpty();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
  }

  @Test
  @DisplayName("BE-22-2: 연장 대기 세션이 last_seen_at+300초 이상 만료되면 연장 요청을 409로 거부하고 종료 정산 후 Redis에서 삭제한다")
  void rejectsExtensionWhenAwaitingSessionRecoveryDeadlineHasExpired() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount controlB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 1, 0, 1, null);
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);

    Instant tAwaitingSeen = BASE_NOW.plus(Duration.ofSeconds(65));
    clock.set(tAwaitingSeen);
    fetchActiveSession(accountA);
    drainOutbox();

    Map<String, Object> awaitingBefore = fetchSessionRow(sessionIdA);
    long eventVersionBefore = ((Number) awaitingBefore.get("event_version")).longValue();
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);

    clock.set(tAwaitingSeen.plus(Duration.ofSeconds(300)));

    // when
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    Map<String, Object> deleteOutboxPending = fetchOutboxRow(sessionIdA, eventVersionBefore + 1L);
    drainOutbox();

    // then
    Map<String, Object> expiredRow = fetchSessionRow(sessionIdA);
    assertThat(expiredRow.get("status")).isEqualTo("COMPLETED");
    assertThat(toEpochMillis(expiredRow.get("last_seen_at")))
        .isEqualTo(tAwaitingSeen.toEpochMilli());
    assertThat(((Number) expiredRow.get("event_version")).longValue())
        .isEqualTo(eventVersionBefore + 1L);
    assertThat(((Number) fetchRoundRows(sessionIdA).get(0).get("planned_focus_seconds")).intValue())
        .isEqualTo(60);
    assertThat(deleteOutboxPending.get("event_type")).isEqualTo("DELETE_SESSION");
    assertThat(deleteOutboxPending.get("status")).isEqualTo("PENDING");
    assertThat(fetchOutboxRow(sessionIdA, eventVersionBefore + 1L).get("status"))
        .isEqualTo("COMPLETED");
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
  }

  @Test
  @DisplayName(
      "BE-22-2: 연장 대기 세션에 누락·null·0·음수·소수·문자열·35791394 초과·누적 int32 오버플로 연장 요청은 400으로 거부하고 last_seen과 계획 시간을 유지한다")
  void rejectsInvalidExtensionMinuteAndInt32OverflowWithoutUpdatingSession() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount controlB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 1, 0, 1, null);
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);

    Instant tAwaitingSeen = BASE_NOW.plus(Duration.ofSeconds(65));
    clock.set(tAwaitingSeen);
    fetchActiveSession(accountA);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundsBeforeA = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
    int outboxCountBeforeA = countOutboxRows(sessionIdA);
    Map<Object, Object> redisBeforeA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    Map<String, Object> controlRowBeforeB = fetchSessionRow(controlSessionIdB);

    clock.set(tAwaitingSeen.plus(Duration.ofSeconds(45)));
    List<String> invalidBodies =
        List.of(
            "{}",
            "{\"extensionMinute\":null}",
            "{\"extensionMinute\":0}",
            "{\"extensionMinute\":-1}",
            "{\"extensionMinute\":5.5}",
            "{\"extensionMinute\":5.0}",
            "{\"extensionMinute\":\"5\"}",
            "{\"extensionMinute\":35791395}",
            "{\"extensionMinute\":2147483648}",
            "{\"extensionMinute\":35791394}");

    // when
    for (String invalidBody : invalidBodies) {
      mockMvc
          .perform(
              post(EXTENSION_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalidBody))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(fetchRoundRows(sessionIdA)).isEqualTo(roundsBeforeA);
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEqualTo(redisBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlRowBeforeB);
  }

  @Test
  @DisplayName(
      "BE-23-1: 연장 완료된 COMPLETED 세션 상세 조회 시 완료 회차·연장 포함 순공·endedAt과 Soft Delete된 To-do 제목을 유지 반환한다")
  void getsCompletedSessionDetailWithExtensionAndSoftDeletedTodoTitle() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount controlB = createActiveAccount();
    Instant t0 = BASE_NOW;
    clock.set(t0);

    long todoIdA = createTodo(accountA.userId(), "삭제 예정 학습");
    String sessionIdA = startSession(accountA, 2, 1, 2, todoIdA);
    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);

    clock.set(t0.plus(Duration.ofSeconds(120)));
    fetchActiveSession(accountA);
    clock.set(t0.plus(Duration.ofSeconds(180)));
    fetchActiveSession(accountA);
    clock.set(t0.plus(Duration.ofSeconds(300)));
    fetchActiveSession(accountA);

    clock.set(t0.plus(Duration.ofSeconds(310)));
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 1))))
        .andExpect(status().isOk());

    clock.set(t0.plus(Duration.ofSeconds(370)));
    fetchActiveSession(accountA);
    Instant tComplete = t0.plus(Duration.ofSeconds(380));
    clock.set(tComplete);
    updateSessionStatus(accountA, sessionIdA, "COMPLETE");
    drainOutbox();

    jdbcTemplate.update(
        "UPDATE todos SET deleted_at = ? WHERE todo_id = ?",
        LocalDateTime.ofInstant(tComplete.plusSeconds(10), ZoneOffset.UTC),
        todoIdA);

    Map<String, Object> sessionBeforeRead = fetchSessionRow(sessionIdA);
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    int outboxCountBefore = countOutboxRows(sessionIdA);

    // when
    MvcResult detailResult =
        mockMvc
            .perform(
                get(SESSION_DETAIL_PATH, sessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.status").value("COMPLETED"))
            .andExpect(jsonPath("$.data.focusMinutes").value(2))
            .andExpect(jsonPath("$.data.breakMinutes").value(1))
            .andExpect(jsonPath("$.data.repeatCount").value(2))
            .andExpect(jsonPath("$.data.currentCount").value(2))
            .andExpect(jsonPath("$.data.totalFocusMinutes").value(5))
            .andExpect(jsonPath("$.data.totalPausedMinutes").value(0))
            .andExpect(jsonPath("$.data.totalBreakMinutes").value(1))
            .andExpect(jsonPath("$.data.todoId").value(todoIdA))
            .andExpect(jsonPath("$.data.todoTitle").value("삭제 예정 학습"))
            .andExpect(jsonPath("$.data.startedAt").value(t0.toString()))
            .andExpect(jsonPath("$.data.endedAt").value(tComplete.toString()))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andReturn();

    // then
    JsonNode data =
        objectMapper.readTree(detailResult.getResponse().getContentAsString()).path("data");
    assertThat(data.has("recordId")).isTrue();
    assertThat(data.path("recordId").isNull()).isTrue();
    assertThat(Instant.parse(data.path("endedAt").asText()).toEpochMilli())
        .isEqualTo(toEpochMillis(sessionBeforeRead.get("updated_at")));
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeRead);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
  }

  @Test
  @DisplayName(
      "BE-23-1: 완료 회차 2개와 미완료 중단 3회차가 있는 To-do 미연결 STOPPED 세션 상세는 currentCount=2·todoTitle=null을 반환한다")
  void getsStoppedSessionDetailCountingOnlyCompletedRoundsAndNullTodoTitle() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    Instant t0 = BASE_NOW;
    clock.set(t0);

    String sessionIdA = startSession(accountA, 2, 1, 3, null);
    clock.set(t0.plus(Duration.ofSeconds(120)));
    fetchActiveSession(accountA);
    clock.set(t0.plus(Duration.ofSeconds(180)));
    fetchActiveSession(accountA);
    clock.set(t0.plus(Duration.ofSeconds(300)));
    fetchActiveSession(accountA);
    clock.set(t0.plus(Duration.ofSeconds(360)));
    fetchActiveSession(accountA);
    Instant tStop = t0.plus(Duration.ofSeconds(425));
    clock.set(tStop);
    updateSessionStatus(accountA, sessionIdA, "STOP");
    drainOutbox();

    Map<String, Object> sessionBeforeRead = fetchSessionRow(sessionIdA);

    // when
    MvcResult detailResult =
        mockMvc
            .perform(
                get(SESSION_DETAIL_PATH, sessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.status").value("STOPPED"))
            .andExpect(jsonPath("$.data.focusMinutes").value(2))
            .andExpect(jsonPath("$.data.breakMinutes").value(1))
            .andExpect(jsonPath("$.data.repeatCount").value(3))
            .andExpect(jsonPath("$.data.currentCount").value(2))
            .andExpect(jsonPath("$.data.totalFocusMinutes").value(5))
            .andExpect(jsonPath("$.data.totalPausedMinutes").value(0))
            .andExpect(jsonPath("$.data.totalBreakMinutes").value(2))
            .andExpect(jsonPath("$.data.todoTitle").isEmpty())
            .andExpect(jsonPath("$.data.startedAt").value(t0.toString()))
            .andExpect(jsonPath("$.data.endedAt").value(tStop.toString()))
            .andReturn();

    // then
    JsonNode data =
        objectMapper.readTree(detailResult.getResponse().getContentAsString()).path("data");
    assertThat(data.has("todoId")).isTrue();
    assertThat(data.path("todoId").isNull()).isTrue();
    assertThat(data.path("todoTitle").isNull()).isTrue();
    assertThat(Instant.parse(data.path("endedAt").asText()).toEpochMilli())
        .isEqualTo(toEpochMillis(sessionBeforeRead.get("updated_at")));
    assertThat(fetchRoundRows(sessionIdA)).hasSize(3);
    assertThat(fetchRoundRows(sessionIdA).get(2).get("focus_completed_at")).isNull();
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeRead);
  }

  @Test
  @DisplayName(
      "BE-23-1: 닫힌 구간이 FOCUS 179초·PAUSE 61초·BREAK 119초인 종료 세션 상세는 초 합산 후 60으로 버림해 2·1·1분을 반환한다")
  void floorsSummedClosedIntervalSecondsPerKindToMinutesInSessionDetail() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    LocalDateTime startedAt = LocalDateTime.ofInstant(BASE_NOW, ZoneOffset.UTC);
    LocalDateTime endedAt = startedAt.plusSeconds(359);
    String sessionId = "session_" + java.util.UUID.randomUUID().toString().replace("-", "");

    FocusSession session =
        new FocusSession(sessionId, accountA.userId(), null, 2, 120, 120, startedAt);
    ReflectionTestUtils.setField(session, "status", FocusSessionStatus.STOPPED);
    ReflectionTestUtils.setField(session, "updatedAt", endedAt);
    ReflectionTestUtils.setField(session, "lastSeenAt", endedAt);
    focusSessionRepository.saveAndFlush(session);

    FocusRound round1 = new FocusRound(sessionId, 1, 120, 120, startedAt);
    ReflectionTestUtils.setField(round1, "focusCompletedAt", startedAt.plusSeconds(181));
    ReflectionTestUtils.setField(round1, "endedAt", startedAt.plusSeconds(300));
    FocusRound savedRound1 = focusRoundRepository.saveAndFlush(round1);

    FocusRound round2 = new FocusRound(sessionId, 2, 120, 120, startedAt.plusSeconds(300));
    ReflectionTestUtils.setField(round2, "endedAt", endedAt);
    FocusRound savedRound2 = focusRoundRepository.saveAndFlush(round2);

    saveClosedInterval(
        savedRound1.getId(), FocusIntervalKind.FOCUS, startedAt, startedAt.plusSeconds(60));
    saveClosedInterval(
        savedRound1.getId(),
        FocusIntervalKind.PAUSE,
        startedAt.plusSeconds(60),
        startedAt.plusSeconds(121));
    saveClosedInterval(
        savedRound1.getId(),
        FocusIntervalKind.FOCUS,
        startedAt.plusSeconds(121),
        startedAt.plusSeconds(181));
    saveClosedInterval(
        savedRound1.getId(),
        FocusIntervalKind.BREAK,
        startedAt.plusSeconds(181),
        startedAt.plusSeconds(300));
    saveClosedInterval(
        savedRound2.getId(), FocusIntervalKind.FOCUS, startedAt.plusSeconds(300), endedAt);

    // when
    MvcResult detailResult =
        mockMvc
            .perform(
                get(SESSION_DETAIL_PATH, sessionId)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionId))
            .andExpect(jsonPath("$.data.status").value("STOPPED"))
            .andExpect(jsonPath("$.data.currentCount").value(1))
            .andExpect(jsonPath("$.data.totalFocusMinutes").value(2))
            .andExpect(jsonPath("$.data.totalPausedMinutes").value(1))
            .andExpect(jsonPath("$.data.totalBreakMinutes").value(1))
            .andExpect(
                jsonPath("$.data.endedAt").value(endedAt.atOffset(ZoneOffset.UTC).toString()))
            .andReturn();

    // then
    JsonNode data =
        objectMapper.readTree(detailResult.getResponse().getContentAsString()).path("data");
    assertThat(data.has("todoId")).isTrue();
    assertThat(data.path("todoId").isNull()).isTrue();
    assertThat(data.path("todoTitle").isNull()).isTrue();
    assertThat(data.path("totalFocusMinutes").asInt()).isEqualTo(179 / 60);
    assertThat(data.path("totalPausedMinutes").asInt()).isEqualTo(61 / 60);
    assertThat(data.path("totalBreakMinutes").asInt()).isEqualTo(119 / 60);
  }

  @Test
  @DisplayName(
      "BE-23-2: 타 사용자의 종료 세션 상세 조회는 403 FOCUS_SESSION_RECORD_VIEW_FORBIDDEN으로 거부하고 기록을 노출하지 않는다")
  void rejectsOtherUserEndedSessionDetailAccessWithoutExposingRecord() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    Long todoIdB = createTodo(accountB.userId(), "B의 비공개 학습");
    clock.set(BASE_NOW);
    String sessionIdB = startSession(accountB, 1, 1, 1, todoIdB);
    clock.set(BASE_NOW.plus(Duration.ofSeconds(30)));
    updateSessionStatus(accountB, sessionIdB, "STOP");
    drainOutbox();

    Map<String, Object> sessionBeforeB = fetchSessionRow(sessionIdB);
    List<Map<String, Object>> roundsBeforeB = fetchRoundRows(sessionIdB);
    List<Map<String, Object>> intervalsBeforeB = fetchIntervalRows(sessionIdB);
    long outboxCountBeforeB = countOutboxRows(sessionIdB);

    // when
    MvcResult forbiddenResult =
        mockMvc
            .perform(
                get(SESSION_DETAIL_PATH, sessionIdB)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.data").doesNotExist())
            .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_RECORD_VIEW_FORBIDDEN"))
            .andReturn();

    // then
    String responseBody = forbiddenResult.getResponse().getContentAsString();
    assertThat(responseBody).doesNotContain(sessionIdB);
    assertThat(responseBody).doesNotContain("B의 비공개 학습");
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(sessionBeforeB);
    assertThat(fetchRoundRows(sessionIdB)).isEqualTo(roundsBeforeB);
    assertThat(fetchIntervalRows(sessionIdB)).isEqualTo(intervalsBeforeB);
    assertThat(countOutboxRows(sessionIdB)).isEqualTo(outboxCountBeforeB);
    assertThat(redisTemplate.hasKey(hashKey(sessionIdB))).isFalse();
  }

  @Test
  @DisplayName(
      "BE-23-2: 잘못된 형식 sessionId는 400 INVALID_SESSION_ID, 존재하지 않는 유효 ID는 404 FOCUS_SESSION_NOT_FOUND로 거부한다")
  void rejectsInvalidFormatOrMissingSessionIdOnSessionDetail() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String controlSessionIdB = startSession(accountB, 25, 5, 1, null);
    drainOutbox();
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> redisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));
    String missingValidSessionId = "session_0123456789abcdef0123456789abcdef";

    // when
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, "invalid-session-id")
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_SESSION_ID"));
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, "session_" + "a".repeat(36))
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_SESSION_ID"));
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, missingValidSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_NOT_FOUND"));

    // then
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(redisBeforeB);
  }

  @Test
  @DisplayName("BE-23-2: 본인의 진행 중 활성 세션 4상태 상세 조회는 409 FOCUS_SESSION_RECORD_NOT_READY로 거부한다")
  void rejectsOwnActiveSessionDetailAcrossAllActiveStates() throws Exception {
    // given
    List<String> activeStates = List.of("FOCUSING", "PAUSED", "RESTING", "AWAITING_EXTENSION");

    // when
    for (String state : activeStates) {
      PreparedSessionFixture fixture = prepareActiveStateFixture(state);
      drainOutbox();
      Map<String, Object> sessionBefore = fetchSessionRow(fixture.sessionId());
      long outboxCountBefore = countOutboxRows(fixture.sessionId());
      Map<Object, Object> redisBefore =
          redisTemplate.opsForHash().entries(hashKey(fixture.sessionId()));

      mockMvc
          .perform(
              get(SESSION_DETAIL_PATH, fixture.sessionId())
                  .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account())))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_RECORD_NOT_READY"));

      assertThat(fetchSessionRow(fixture.sessionId())).isEqualTo(sessionBefore);
      assertThat(countOutboxRows(fixture.sessionId())).isEqualTo(outboxCountBefore);
      assertThat(redisTemplate.opsForHash().entries(hashKey(fixture.sessionId())))
          .isEqualTo(redisBefore);
    }

    // then
    assertThat(activeStates).hasSize(4);
  }

  @Test
  @DisplayName("BE-23-2: 복수 오류 조합 요청은 인증→형식→존재→소유권→종료 순서로 검증해 우선 오류 코드를 반환한다")
  void enforcesAuthFormatExistenceOwnershipTerminalOrderOnSessionDetail() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    Long todoIdB = createTodo(accountB.userId(), "B의 진행 중 할 일");
    clock.set(BASE_NOW);
    String activeSessionIdB = startSession(accountB, 25, 5, 2, todoIdB);
    drainOutbox();
    Map<String, Object> sessionBeforeB = fetchSessionRow(activeSessionIdB);
    long outboxCountBeforeB = countOutboxRows(activeSessionIdB);
    Map<Object, Object> redisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(activeSessionIdB));

    // when
    mockMvc
        .perform(get(SESSION_DETAIL_PATH, "invalid-session-id"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist());
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, "bad$id").header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_SESSION_ID"));
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, "session_fedcba9876543210fedcba9876543210")
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_NOT_FOUND"));
    MvcResult ownershipBeforeTerminalResult =
        mockMvc
            .perform(
                get(SESSION_DETAIL_PATH, activeSessionIdB)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.data").doesNotExist())
            .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_RECORD_VIEW_FORBIDDEN"))
            .andReturn();

    // then
    String responseBody = ownershipBeforeTerminalResult.getResponse().getContentAsString();
    assertThat(responseBody).doesNotContain(activeSessionIdB);
    assertThat(responseBody).doesNotContain("B의 진행 중 할 일");
    assertThat(fetchSessionRow(activeSessionIdB)).isEqualTo(sessionBeforeB);
    assertThat(countOutboxRows(activeSessionIdB)).isEqualTo(outboxCountBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(activeSessionIdB)))
        .isEqualTo(redisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-24-1: 주간 목록 조회는 Asia/Seoul 월~일 기간 내 본인 종료 세션만 started_at DESC로 페이징 반환하고 회고·삭제 To-do·버림 순공을 대조한다")
  void listsOwnEndedSessionsForWeekWithOrderingPaginationReflectionAndDeletedTodo()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    long deletedTodoIdA = createTodo(accountA.userId(), "삭제된 주간 할 일");
    long activeTodoIdA = createTodo(accountA.userId(), "월요일 시작 할 일");
    jdbcTemplate.update(
        "UPDATE todos SET deleted_at = ? WHERE todo_id = ?",
        LocalDateTime.of(2026, 12, 6, 14, 50, 0),
        deletedTodoIdA);

    String latestIdA =
        saveEndedSessionFixture(
            accountA.userId(),
            deletedTodoIdA,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 6, 14, 30, 0),
            LocalDateTime.of(2026, 12, 6, 14, 35, 0),
            179);
    long recordIdA = insertReflection(latestIdA, 5, "주말 마무리");

    String middleIdA =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.STOPPED,
            LocalDateTime.of(2026, 12, 2, 1, 0, 0),
            LocalDateTime.of(2026, 12, 2, 1, 4, 0),
            125);
    String earliestIdA =
        saveEndedSessionFixture(
            accountA.userId(),
            activeTodoIdA,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 11, 29, 15, 0, 0),
            LocalDateTime.of(2026, 11, 29, 15, 5, 0),
            60);
    String outOfWeekIdA =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 11, 29, 14, 59, 59),
            LocalDateTime.of(2026, 11, 29, 15, 10, 0),
            300);
    String sessionIdB =
        saveEndedSessionFixture(
            accountB.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 2, 3, 0, 0),
            LocalDateTime.of(2026, 12, 2, 3, 10, 0),
            300);
    Map<String, Object> controlBeforeB = fetchSessionRow(sessionIdB);

    // when
    MvcResult page0Result =
        mockMvc
            .perform(
                get(SESSION_LIST_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .param("period", "WEEK")
                    .param("date", "2026-12-02")
                    .param("page", "0")
                    .param("size", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(3))
            .andExpect(jsonPath("$.data.completedCount").value(2))
            .andExpect(jsonPath("$.data.session.length()").value(2))
            .andExpect(jsonPath("$.data.session[0].sessionId").value(latestIdA))
            .andExpect(jsonPath("$.data.session[0].status").value("COMPLETED"))
            .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(2))
            .andExpect(jsonPath("$.data.session[0].todoTitle").value("삭제된 주간 할 일"))
            .andExpect(jsonPath("$.data.session[0].recordId").value(recordIdA))
            .andExpect(jsonPath("$.data.session[0].reflection").value("주말 마무리"))
            .andExpect(jsonPath("$.data.session[0].endedAt").value("2026-12-06T14:35:00Z"))
            .andExpect(jsonPath("$.data.session[1].sessionId").value(middleIdA))
            .andExpect(jsonPath("$.data.session[1].status").value("STOPPED"))
            .andExpect(jsonPath("$.data.session[1].totalFocusMinutes").value(2))
            .andExpect(jsonPath("$.data.session[1].endedAt").value("2026-12-02T01:04:00Z"))
            .andReturn();
    MvcResult page1Result =
        mockMvc
            .perform(
                get(SESSION_LIST_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .param("period", "WEEK")
                    .param("date", "2026-12-02")
                    .param("page", "1")
                    .param("size", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(3))
            .andExpect(jsonPath("$.data.completedCount").value(2))
            .andExpect(jsonPath("$.data.session.length()").value(1))
            .andExpect(jsonPath("$.data.session[0].sessionId").value(earliestIdA))
            .andExpect(jsonPath("$.data.session[0].currentCount").isNumber())
            .andExpect(jsonPath("$.data.session[0].todoTitle").value("월요일 시작 할 일"))
            .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(1))
            .andReturn();
    mockMvc
        .perform(
            get(SESSION_LIST_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("todoId", Long.toString(activeTodoIdA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.completedCount").value(1))
        .andExpect(jsonPath("$.data.session.length()").value(1))
        .andExpect(jsonPath("$.data.session[0].sessionId").value(earliestIdA))
        .andExpect(jsonPath("$.data.session[0].currentCount").isNumber())
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("월요일 시작 할 일"));

    // then
    JsonNode middleItem =
        objectMapper
            .readTree(page0Result.getResponse().getContentAsString())
            .path("data")
            .path("session")
            .get(1);
    assertThat(middleItem.path("todoTitle").isNull()).isTrue();
    assertThat(middleItem.path("recordId").isNull()).isTrue();
    assertThat(middleItem.path("reflection").isNull()).isTrue();
    assertThat(page0Result.getResponse().getContentAsString())
        .doesNotContain(outOfWeekIdA)
        .doesNotContain(sessionIdB);
    assertThat(page1Result.getResponse().getContentAsString())
        .doesNotContain(outOfWeekIdA)
        .doesNotContain(sessionIdB);
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(controlBeforeB);
  }

  @Test
  @DisplayName("BE-24-1: 집중 세션 목록 조회는 본인의 진행 중 활성 4상태 세션을 제외하고 종료 세션만 반환한다")
  void excludesAllFourActiveStatesFromSessionList() throws Exception {
    // given
    List<String> activeStates = List.of("FOCUSING", "PAUSED", "RESTING", "AWAITING_EXTENSION");

    // when
    for (String state : activeStates) {
      PreparedSessionFixture activeFixture = prepareActiveStateFixture(state);
      drainOutbox();
      String completedId =
          saveEndedSessionFixture(
              activeFixture.account().userId(),
              null,
              FocusSessionStatus.COMPLETED,
              LocalDateTime.of(2026, 10, 13, 0, 30, 0),
              LocalDateTime.of(2026, 10, 13, 0, 35, 0),
              300);
      Map<String, Object> activeBefore = fetchSessionRow(activeFixture.sessionId());
      Map<Object, Object> redisBefore =
          redisTemplate.opsForHash().entries(hashKey(activeFixture.sessionId()));

      MvcResult listResult =
          mockMvc
              .perform(
                  get(SESSION_LIST_PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(activeFixture.account()))
                      .param("period", "DAY")
                      .param("date", "2026-10-13"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.totalElements").value(1))
              .andExpect(jsonPath("$.data.session.length()").value(1))
              .andExpect(jsonPath("$.data.session[0].sessionId").value(completedId))
              .andReturn();

      assertThat(listResult.getResponse().getContentAsString())
          .doesNotContain(activeFixture.sessionId());
      assertThat(fetchSessionRow(activeFixture.sessionId())).isEqualTo(activeBefore);
      assertThat(redisTemplate.opsForHash().entries(hashKey(activeFixture.sessionId())))
          .isEqualTo(redisBefore);
    }

    // then
    assertThat(activeStates).hasSize(4);
  }

  @Test
  @DisplayName("BE-24-1: DAY·MONTH 목록 조회는 Asia/Seoul 날짜 경계를 started_at 기준으로 필터링해 반환한다")
  void filtersSessionListByDayAndMonthUsingKstStartedAtBoundaries() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    String prevMonthLastSecondId =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 11, 30, 14, 59, 59),
            LocalDateTime.of(2026, 11, 30, 15, 5, 0),
            300);
    String decFirstLastSecondId =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 1, 14, 59, 59),
            LocalDateTime.of(2026, 12, 1, 15, 10, 0),
            600);
    String decSecondMidnightCrossDayEndId =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.STOPPED,
            LocalDateTime.of(2026, 12, 1, 15, 0, 0),
            LocalDateTime.of(2026, 12, 2, 15, 10, 0),
            600);
    String nextMonthFirstSecondId =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 31, 15, 0, 0),
            LocalDateTime.of(2026, 12, 31, 15, 10, 0),
            600);

    // when
    MvcResult dayResult =
        mockMvc
            .perform(
                get(SESSION_LIST_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .param("period", "DAY")
                    .param("date", "2026-12-02"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andExpect(
                jsonPath("$.data.session[0].sessionId").value(decSecondMidnightCrossDayEndId))
            .andReturn();
    MvcResult monthResult =
        mockMvc
            .perform(
                get(SESSION_LIST_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .param("period", "MONTH")
                    .param("date", "2026-12-02"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.totalElements").value(2))
            .andExpect(
                jsonPath("$.data.session[0].sessionId").value(decSecondMidnightCrossDayEndId))
            .andExpect(jsonPath("$.data.session[1].sessionId").value(decFirstLastSecondId))
            .andReturn();

    // then
    assertThat(dayResult.getResponse().getContentAsString())
        .doesNotContain(prevMonthLastSecondId)
        .doesNotContain(decFirstLastSecondId)
        .doesNotContain(nextMonthFirstSecondId);
    assertThat(monthResult.getResponse().getContentAsString())
        .doesNotContain(prevMonthLastSecondId)
        .doesNotContain(nextMonthFirstSecondId);
  }

  @Test
  @DisplayName(
      "BE-24-2: 조건 일치 종료 세션이 0건인 사용자는 타 사용자 종료 세션과 본인 활성 세션이 있어도 전 기간·페이지에서 200 빈 목록을 반환한다")
  void returnsEmpty200ListWhenAccountHasNoMatchingEndedSessionsDespiteOtherUserAndOwnActiveSession()
      throws Exception {
    // given
    clock.set(Instant.parse("2026-12-02T01:00:00Z"));
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String activeSessionIdA = startSession(accountA, 25, 5, 2, null);
    drainOutbox();

    long todoIdB = createTodo(accountB.userId(), "B의 비공개 완료 할 일");
    String endedIdB1 =
        saveEndedSessionFixture(
            accountB.userId(),
            todoIdB,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 2, 0, 0, 0),
            LocalDateTime.of(2026, 12, 2, 0, 25, 0),
            1500);
    insertReflection(endedIdB1, 5, "B 회고");
    String endedIdB2 =
        saveEndedSessionFixture(
            accountB.userId(),
            null,
            FocusSessionStatus.STOPPED,
            LocalDateTime.of(2026, 12, 2, 2, 0, 0),
            LocalDateTime.of(2026, 12, 2, 2, 10, 0),
            600);
    String endedIdB3 =
        saveEndedSessionFixture(
            accountB.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 2, 4, 0, 0),
            LocalDateTime.of(2026, 12, 2, 4, 25, 0),
            1500);

    Map<String, Object> activeBeforeA = fetchSessionRow(activeSessionIdA);
    Map<Object, Object> redisBeforeA =
        redisTemplate.opsForHash().entries(hashKey(activeSessionIdA));
    Map<String, Object> controlBeforeB1 = fetchSessionRow(endedIdB1);

    // when
    List<String> periods = List.of("DAY", "WEEK", "MONTH");
    for (String period : periods) {
      for (int page = 0; page <= 1; page++) {
        MvcResult result =
            mockMvc
                .perform(
                    get(SESSION_LIST_PATH)
                        .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                        .param("period", period)
                        .param("date", "2026-12-02")
                        .param("page", Integer.toString(page))
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.page").value(page))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.session.length()").value(0))
                .andReturn();
        assertThat(result.getResponse().getContentAsString())
            .doesNotContain(endedIdB1)
            .doesNotContain(endedIdB2)
            .doesNotContain(endedIdB3)
            .doesNotContain(activeSessionIdA)
            .doesNotContain("B의 비공개 완료 할 일");
      }
    }

    // then
    assertThat(fetchSessionRow(activeSessionIdA)).isEqualTo(activeBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(activeSessionIdA)))
        .isEqualTo(redisBeforeA);
    assertThat(fetchSessionRow(endedIdB1)).isEqualTo(controlBeforeB1);
  }

  @Test
  @DisplayName(
      "BE-24-2: 회고 없는 본인 종료 세션 1건은 전 기간·페이지에서 누락 없이 본인 것만 반환하고 타 사용자 종료 세션과 본인 활성 세션은 제외한다")
  void isolatesOwnSingleEndedSessionWithoutReflectionAcrossAllPagesFromOtherUserSessions()
      throws Exception {
    // given
    clock.set(Instant.parse("2026-12-02T01:00:00Z"));
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String activeSessionIdA = startSession(accountA, 25, 5, 2, null);
    clock.set(Instant.parse("2026-12-02T01:00:10Z"));
    updateSessionStatus(accountA, activeSessionIdA, "PAUSE");
    drainOutbox();

    String endedIdA =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.STOPPED,
            LocalDateTime.of(2026, 12, 2, 0, 10, 0),
            LocalDateTime.of(2026, 12, 2, 0, 20, 0),
            600);
    String endedIdB1 =
        saveEndedSessionFixture(
            accountB.userId(),
            null,
            FocusSessionStatus.COMPLETED,
            LocalDateTime.of(2026, 12, 2, 0, 30, 0),
            LocalDateTime.of(2026, 12, 2, 0, 55, 0),
            1500);
    String endedIdB2 =
        saveEndedSessionFixture(
            accountB.userId(),
            null,
            FocusSessionStatus.STOPPED,
            LocalDateTime.of(2026, 12, 2, 2, 0, 0),
            LocalDateTime.of(2026, 12, 2, 2, 15, 0),
            900);

    Map<String, Object> activeBeforeA = fetchSessionRow(activeSessionIdA);
    Map<Object, Object> redisBeforeA =
        redisTemplate.opsForHash().entries(hashKey(activeSessionIdA));
    Map<String, Object> controlBeforeB1 = fetchSessionRow(endedIdB1);

    // when
    List<String> periods = List.of("DAY", "WEEK", "MONTH");
    for (String period : periods) {
      MvcResult page0Result =
          mockMvc
              .perform(
                  get(SESSION_LIST_PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                      .param("period", period)
                      .param("date", "2026-12-02")
                      .param("page", "0")
                      .param("size", "1"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.page").value(0))
              .andExpect(jsonPath("$.data.size").value(1))
              .andExpect(jsonPath("$.data.totalElements").value(1))
              .andExpect(jsonPath("$.data.session.length()").value(1))
              .andExpect(jsonPath("$.data.session[0].sessionId").value(endedIdA))
              .andExpect(jsonPath("$.data.session[0].status").value("STOPPED"))
              .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(10))
              .andReturn();
      JsonNode item =
          objectMapper
              .readTree(page0Result.getResponse().getContentAsString())
              .path("data")
              .path("session")
              .get(0);
      assertThat(item.path("recordId").isNull()).isTrue();
      assertThat(item.path("reflection").isNull()).isTrue();
      assertThat(page0Result.getResponse().getContentAsString())
          .doesNotContain(endedIdB1)
          .doesNotContain(endedIdB2)
          .doesNotContain(activeSessionIdA);

      MvcResult page1Result =
          mockMvc
              .perform(
                  get(SESSION_LIST_PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                      .param("period", period)
                      .param("date", "2026-12-02")
                      .param("page", "1")
                      .param("size", "1"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.page").value(1))
              .andExpect(jsonPath("$.data.size").value(1))
              .andExpect(jsonPath("$.data.totalElements").value(1))
              .andExpect(jsonPath("$.data.session.length()").value(0))
              .andReturn();
      assertThat(page1Result.getResponse().getContentAsString())
          .doesNotContain(endedIdB1)
          .doesNotContain(endedIdB2)
          .doesNotContain(activeSessionIdA);
    }

    // then
    assertThat(fetchSessionRow(activeSessionIdA)).isEqualTo(activeBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(activeSessionIdA)))
        .isEqualTo(redisBeforeA);
    assertThat(fetchSessionRow(endedIdB1)).isEqualTo(controlBeforeB1);
  }

  @Test
  @DisplayName(
      "BE-33-1: FOCUSING·PAUSED·RESTING 활성 세션 재접속 조회는 동일 세션을 복원하고 updated_at을 유지한 채 last_seen·version·Outbox·Redis를 동기화한다")
  void restoresFocusingPausedAndRestingActiveSessionsAndSyncsHeartbeatToMysqlOutboxAndRedis()
      throws Exception {
    // given
    List<String> targetStates = List.of("FOCUSING", "PAUSED", "RESTING");

    // when
    for (String targetState : targetStates) {
      PreparedSessionFixture fixture = prepareActiveStateFixture(targetState);
      TestAccount accountB = createActiveAccount();
      String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
      drainOutbox();

      Map<String, Object> sessionBeforeA = fetchSessionRow(fixture.sessionId());
      long versionBeforeA = ((Number) sessionBeforeA.get("event_version")).longValue();
      long updatedAtBeforeA = toEpochMillis(sessionBeforeA.get("updated_at"));
      int outboxCountBeforeA = countOutboxRows(fixture.sessionId());
      Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
      Map<Object, Object> redisBeforeB =
          redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

      Instant pollTime =
          Instant.ofEpochMilli(toEpochMillis(sessionBeforeA.get("last_seen_at"))).plusSeconds(45);
      clock.set(pollTime);

      MvcResult activeResult =
          mockMvc
              .perform(
                  get(ACTIVE_SESSION_PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account())))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.serverTime").value(pollTime.toString()))
              .andExpect(jsonPath("$.data.session.sessionId").value(fixture.sessionId()))
              .andExpect(jsonPath("$.data.session.status").value(targetState))
              .andExpect(jsonPath("$.data.session.currentCycle").value(1))
              .andReturn();

      JsonNode sessionNode =
          objectMapper
              .readTree(activeResult.getResponse().getContentAsString())
              .path("data")
              .path("session");
      if ("PAUSED".equals(targetState)) {
        assertThat(sessionNode.path("phaseEndsAt").isNull()).isTrue();
        assertThat(sessionNode.path("phaseRemainingSeconds").asLong()).isGreaterThan(0L);
      } else {
        assertThat(sessionNode.path("phaseEndsAt").isTextual()).isTrue();
        assertThat(sessionNode.path("phaseRemainingSeconds").asLong()).isGreaterThan(0L);
        assertThat(Instant.parse(sessionNode.path("phaseEndsAt").asText()))
            .isEqualTo(pollTime.plusSeconds(sessionNode.path("phaseRemainingSeconds").asLong()));
      }

      Map<String, Object> sessionAfterA = fetchSessionRow(fixture.sessionId());
      assertThat(toEpochMillis(sessionAfterA.get("last_seen_at")))
          .isEqualTo(pollTime.toEpochMilli());
      assertThat(toEpochMillis(sessionAfterA.get("updated_at"))).isEqualTo(updatedAtBeforeA);
      assertThat(((Number) sessionAfterA.get("event_version")).longValue())
          .isEqualTo(versionBeforeA + 1L);
      assertThat(countOutboxRows(fixture.sessionId())).isEqualTo(outboxCountBeforeA + 1);

      drainOutbox();

      Map<String, Object> outboxRow = fetchOutboxRow(fixture.sessionId(), versionBeforeA + 1L);
      assertThat(outboxRow.get("status")).isEqualTo("COMPLETED");
      Map<Object, Object> redisAfterA =
          redisTemplate.opsForHash().entries(hashKey(fixture.sessionId()));
      assertThat(redisAfterA.get("users_id")).isEqualTo(fixture.account().userId());
      assertThat(redisAfterA.get("last_seen_at")).isEqualTo(Long.toString(pollTime.toEpochMilli()));
      assertThat(redisAfterA.get("recovery_deadline_at"))
          .isEqualTo(Long.toString(pollTime.toEpochMilli() + 300_000L));
      assertThat(redisAfterA.get("event_version")).isEqualTo(Long.toString(versionBeforeA + 1L));
      assertThat(redisTemplate.opsForValue().get(versionKey(fixture.sessionId())))
          .isEqualTo(Long.toString(versionBeforeA + 1L));
      assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
      assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
          .isEqualTo(redisBeforeB);
    }

    // then
    assertThat(targetStates).hasSize(3);
  }

  @Test
  @DisplayName(
      "BE-33-1: AWAITING_EXTENSION 활성 세션 재접속 조회는 currentCycle=totalCycles=repeatCount·remainingCycles=0·phaseRemainingSeconds=0·phaseEndsAt=null을 반환하고 폴링을 동기화한다")
  void restoresAwaitingExtensionActiveSessionWithZeroRemainingAndNullPhaseEndsAt()
      throws Exception {
    // given
    PreparedSessionFixture fixture = prepareActiveStateFixture("AWAITING_EXTENSION");
    TestAccount accountB = createActiveAccount();
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(fixture.sessionId());
    int repeatCount = ((Number) sessionBeforeA.get("repeat_count")).intValue();
    long versionBeforeA = ((Number) sessionBeforeA.get("event_version")).longValue();
    long updatedAtBeforeA = toEpochMillis(sessionBeforeA.get("updated_at"));
    int outboxCountBeforeA = countOutboxRows(fixture.sessionId());
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> redisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant pollTime =
        Instant.ofEpochMilli(toEpochMillis(sessionBeforeA.get("last_seen_at"))).plusSeconds(60);
    clock.set(pollTime);

    // when
    MvcResult activeResult =
        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.serverTime").value(pollTime.toString()))
            .andExpect(jsonPath("$.data.session.sessionId").value(fixture.sessionId()))
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.repeatCount").value(repeatCount))
            .andExpect(jsonPath("$.data.session.currentCycle").value(repeatCount))
            .andExpect(jsonPath("$.data.session.totalCycles").value(repeatCount))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();
    drainOutbox();

    // then
    JsonNode sessionNode =
        objectMapper
            .readTree(activeResult.getResponse().getContentAsString())
            .path("data")
            .path("session");
    assertThat(sessionNode.path("phaseEndsAt").isNull()).isTrue();
    Map<String, Object> sessionAfterA = fetchSessionRow(fixture.sessionId());
    assertThat(toEpochMillis(sessionAfterA.get("last_seen_at"))).isEqualTo(pollTime.toEpochMilli());
    assertThat(toEpochMillis(sessionAfterA.get("updated_at"))).isEqualTo(updatedAtBeforeA);
    assertThat(((Number) sessionAfterA.get("event_version")).longValue())
        .isEqualTo(versionBeforeA + 1L);
    assertThat(countOutboxRows(fixture.sessionId())).isEqualTo(outboxCountBeforeA + 1);
    assertThat(fetchOutboxRow(fixture.sessionId(), versionBeforeA + 1L).get("status"))
        .isEqualTo("COMPLETED");
    Map<Object, Object> redisAfterA =
        redisTemplate.opsForHash().entries(hashKey(fixture.sessionId()));
    assertThat(redisAfterA.get("users_id")).isEqualTo(fixture.account().userId());
    assertThat(redisAfterA.get("last_seen_at")).isEqualTo(Long.toString(pollTime.toEpochMilli()));
    assertThat(redisAfterA.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(pollTime.toEpochMilli() + 300_000L));
    assertThat(redisAfterA.get("event_version")).isEqualTo(Long.toString(versionBeforeA + 1L));
    assertThat(redisTemplate.opsForValue().get(versionKey(fixture.sessionId())))
        .isEqualTo(Long.toString(versionBeforeA + 1L));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(redisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-33-2: COMPLETED·STOPPED 종료 세션만 있거나 세션이 없는 사용자의 활성 조회는 200 data.session=null을 반환하고 종료 세션을 부활시키지 않는다")
  void returnsNullActiveSessionForCompletedAndStoppedOnlyAccountsWithoutResurrection()
      throws Exception {
    // given
    TestAccount completedOnlyA = createActiveAccount();
    TestAccount stoppedOnlyA = createActiveAccount();
    TestAccount emptyA = createActiveAccount();
    TestAccount controlB = createActiveAccount();

    clock.set(BASE_NOW);
    String completedSessionId = startSession(completedOnlyA, 1, 1, 1, null);
    clock.set(BASE_NOW.plusSeconds(60));
    updateSessionStatus(completedOnlyA, completedSessionId, "COMPLETE");

    clock.set(BASE_NOW);
    String stoppedSessionId = startSession(stoppedOnlyA, 25, 5, 2, null);
    clock.set(BASE_NOW.plusSeconds(30));
    updateSessionStatus(stoppedOnlyA, stoppedSessionId, "STOP");

    String controlSessionIdB = startSession(controlB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> completedBefore = fetchSessionRow(completedSessionId);
    int completedOutboxBefore = countOutboxRows(completedSessionId);
    Map<String, Object> stoppedBefore = fetchSessionRow(stoppedSessionId);
    int stoppedOutboxBefore = countOutboxRows(stoppedSessionId);
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    List<TestAccount> targetAccounts = List.of(completedOnlyA, stoppedOnlyA, emptyA);
    for (TestAccount account : targetAccounts) {
      for (int attempt = 0; attempt < 2; attempt++) {
        MvcResult result =
            mockMvc
                .perform(
                    get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(account)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.serverTime").doesNotExist())
                .andReturn();
        JsonNode dataNode =
            objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        assertThat(dataNode.has("session")).isTrue();
        assertThat(dataNode.path("session").isNull()).isTrue();
      }
    }

    // then
    assertThat(fetchSessionRow(completedSessionId)).isEqualTo(completedBefore);
    assertThat(countOutboxRows(completedSessionId)).isEqualTo(completedOutboxBefore);
    assertThat(redisTemplate.hasKey(hashKey(completedSessionId))).isFalse();
    assertThat(fetchSessionRow(stoppedSessionId)).isEqualTo(stoppedBefore);
    assertThat(countOutboxRows(stoppedSessionId)).isEqualTo(stoppedOutboxBefore);
    assertThat(redisTemplate.hasKey(hashKey(stoppedSessionId))).isFalse();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-33-2: MySQL이 종료 상태일 때 Redis에 오래된 활성 키가 남아 있어도 활성 세션으로 복원하지 않고 Outbox 처리 후 캐시 정리와 후속 조회를 유지한다")
  void ignoresStaleRedisActiveKeysWhenMysqlSessionIsTerminalAndConvergesCleanupViaOutbox()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    clock.set(BASE_NOW.plusSeconds(40));
    updateSessionStatus(accountA, sessionIdA, "STOP");

    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isTrue();
    Map<String, Object> stoppedBeforeA = fetchSessionRow(sessionIdA);
    int outboxCountBeforeA = countOutboxRows(sessionIdA);
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    MvcResult beforeDrainResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.serverTime").doesNotExist())
            .andReturn();
    drainOutbox();
    MvcResult afterDrainResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.serverTime").doesNotExist())
            .andReturn();

    // then
    JsonNode beforeDrainData =
        objectMapper.readTree(beforeDrainResult.getResponse().getContentAsString()).path("data");
    JsonNode afterDrainData =
        objectMapper.readTree(afterDrainResult.getResponse().getContentAsString()).path("data");
    assertThat(beforeDrainData.has("session")).isTrue();
    assertThat(beforeDrainData.path("session").isNull()).isTrue();
    assertThat(afterDrainData.has("session")).isTrue();
    assertThat(afterDrainData.path("session").isNull()).isTrue();
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(stoppedBeforeA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-01: 마지막 기본 회차 종료 직전·정각·직후 active GET 조회 시 정각부터 AWAITING_EXTENSION으로 자동 전환되고 열린 구간 0개·추가 휴식 없음을 유지한다")
  void transitionsToAwaitingExtensionAtAndAfterLastDefaultRoundBoundaryViaActiveGet()
      throws Exception {
    // given
    TestAccount accountExact = createActiveAccount();
    TestAccount accountAfter = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String exactSessionId = startSession(accountExact, 1, 1, 2, null);
    String afterSessionId = startSession(accountAfter, 1, 1, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    for (long elapsed : List.of(30L, 60L, 90L, 120L, 150L)) {
      clock.set(BASE_NOW.plusSeconds(elapsed));
      mockMvc
          .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
          .andExpect(status().isOk());
      mockMvc
          .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountAfter)))
          .andExpect(status().isOk());
    }

    // when
    clock.set(BASE_NOW.plusSeconds(179));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.currentCycle").value(2))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(1))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1))
        .andExpect(
            jsonPath("$.data.session.phaseEndsAt").value(BASE_NOW.plusSeconds(180).toString()));

    Instant exactBoundary = BASE_NOW.plusSeconds(180);
    clock.set(exactBoundary);
    MvcResult exactResult =
        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.session.sessionId").value(exactSessionId))
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.currentCycle").value(2))
            .andExpect(jsonPath("$.data.session.totalCycles").value(2))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();

    Instant afterBoundary = BASE_NOW.plusSeconds(181);
    clock.set(afterBoundary);
    MvcResult afterResult =
        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountAfter)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.session.sessionId").value(afterSessionId))
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.currentCycle").value(2))
            .andExpect(jsonPath("$.data.session.totalCycles").value(2))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();
    drainOutbox();

    // then
    JsonNode exactSessionNode =
        objectMapper
            .readTree(exactResult.getResponse().getContentAsString())
            .path("data")
            .path("session");
    JsonNode afterSessionNode =
        objectMapper
            .readTree(afterResult.getResponse().getContentAsString())
            .path("data")
            .path("session");
    assertThat(exactSessionNode.path("phaseEndsAt").isNull()).isTrue();
    assertThat(afterSessionNode.path("phaseEndsAt").isNull()).isTrue();

    for (String sessionId : List.of(exactSessionId, afterSessionId)) {
      List<Map<String, Object>> rounds = fetchRoundRows(sessionId);
      List<Map<String, Object>> intervals = fetchIntervalRows(sessionId);
      assertThat(rounds).hasSize(2);
      assertThat(toEpochMillis(rounds.get(1).get("focus_completed_at")))
          .isEqualTo(exactBoundary.toEpochMilli());
      assertThat(intervals.stream().filter(row -> row.get("ended_at") == null).count())
          .isEqualTo(0L);
      long round2Id = ((Number) rounds.get(1).get("round_id")).longValue();
      assertThat(
              intervals.stream()
                  .filter(
                      row ->
                          ((Number) row.get("round_id")).longValue() == round2Id
                              && "BREAK".equals(row.get("kind")))
                  .count())
          .isEqualTo(0L);
    }

    Map<String, Object> exactSessionRow = fetchSessionRow(exactSessionId);
    assertThat(exactSessionRow.get("status")).isEqualTo("AWAITING_EXTENSION");
    assertThat(redisTemplate.opsForHash().entries(hashKey(exactSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(exactBoundary.toEpochMilli()));
    assertThat(redisTemplate.opsForHash().entries(hashKey(afterSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(afterBoundary.toEpochMilli()));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-01: 마지막 연장 집중 종료 직전·정각·직후 active GET 조회 시에도 추가 휴식 없이 AWAITING_EXTENSION으로 재전환되고 마지막 회차를 유지한다")
  void transitionsBackToAwaitingExtensionAtAndAfterExtensionBoundaryViaActiveGet()
      throws Exception {
    // given
    TestAccount accountExact = createActiveAccount();
    TestAccount accountAfter = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String exactSessionId = startSession(accountExact, 1, 1, 1, null);
    String afterSessionId = startSession(accountAfter, 1, 1, 1, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    clock.set(BASE_NOW.plusSeconds(30));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountAfter)))
        .andExpect(status().isOk());

    Instant baseCompletedAt = BASE_NOW.plusSeconds(60);
    clock.set(baseCompletedAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountAfter)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));

    Instant extStart = BASE_NOW.plusSeconds(70);
    clock.set(extStart);
    mockMvc
        .perform(
            post(EXTENSION_PATH, exactSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountExact))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 1))))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(EXTENSION_PATH, afterSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountAfter))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 1))))
        .andExpect(status().isOk());

    clock.set(extStart.plusSeconds(30));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountAfter)))
        .andExpect(status().isOk());

    // when
    clock.set(extStart.plusSeconds(59));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.currentCycle").value(1))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1))
        .andExpect(
            jsonPath("$.data.session.phaseEndsAt").value(extStart.plusSeconds(60).toString()));

    Instant extEndExact = extStart.plusSeconds(60);
    clock.set(extEndExact);
    MvcResult exactResult =
        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExact)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.currentCycle").value(1))
            .andExpect(jsonPath("$.data.session.totalCycles").value(1))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();

    Instant extEndAfter = extStart.plusSeconds(61);
    clock.set(extEndAfter);
    MvcResult afterResult =
        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountAfter)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.currentCycle").value(1))
            .andExpect(jsonPath("$.data.session.totalCycles").value(1))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();
    drainOutbox();

    // then
    assertThat(
            objectMapper
                .readTree(exactResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .path("phaseEndsAt")
                .isNull())
        .isTrue();
    assertThat(
            objectMapper
                .readTree(afterResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .path("phaseEndsAt")
                .isNull())
        .isTrue();

    for (String sessionId : List.of(exactSessionId, afterSessionId)) {
      List<Map<String, Object>> rounds = fetchRoundRows(sessionId);
      List<Map<String, Object>> intervals = fetchIntervalRows(sessionId);
      assertThat(rounds).hasSize(1);
      assertThat(((Number) rounds.get(0).get("planned_focus_seconds")).intValue()).isEqualTo(120);
      assertThat(toEpochMillis(rounds.get(0).get("focus_completed_at")))
          .isEqualTo(baseCompletedAt.toEpochMilli());
      assertThat(intervals.stream().filter(row -> row.get("ended_at") == null).count())
          .isEqualTo(0L);
      assertThat(intervals.stream().filter(row -> "BREAK".equals(row.get("kind"))).count())
          .isEqualTo(0L);
    }

    assertThat(redisTemplate.opsForHash().entries(hashKey(exactSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(extEndExact.toEpochMilli()));
    assertThat(redisTemplate.opsForHash().entries(hashKey(afterSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(extEndAfter.toEpochMilli()));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-02: AWAITING_EXTENSION에서 COMPLETE 요청 시 대기 시간 미집계로 COMPLETED 종료·삭제 Outbox·Redis 정리되며 후속 상태 변경은 409로 거부한다")
  void completesAwaitingExtensionWithoutWaitingTimeAggregationAndCleansUpCache() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 1, 1, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    for (long elapsed : List.of(30L, 60L, 90L, 120L, 150L, 180L)) {
      clock.set(BASE_NOW.plusSeconds(elapsed));
      mockMvc
          .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
          .andExpect(status().isOk());
    }
    drainOutbox();

    List<Map<String, Object>> intervalsBeforeComplete = fetchIntervalRows(sessionIdA);
    assertThat(intervalsBeforeComplete.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(0L);
    Map<String, Object> sessionBeforeComplete = fetchSessionRow(sessionIdA);
    long versionBeforeComplete = ((Number) sessionBeforeComplete.get("event_version")).longValue();
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant completeAt = BASE_NOW.plusSeconds(300);
    clock.set(completeAt);

    // when
    MvcResult completeResult =
        mockMvc
            .perform(
                patch(STATUS_PATH, sessionIdA)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("action", "COMPLETE"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").value(sessionIdA))
            .andExpect(jsonPath("$.data.previousStatus").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.status").value("COMPLETED"))
            .andExpect(jsonPath("$.data.action").value("COMPLETE"))
            .andExpect(jsonPath("$.data.currentCycle").value(2))
            .andExpect(jsonPath("$.data.totalCycles").value(2))
            .andExpect(jsonPath("$.data.remainingCycles").value(0))
            .andReturn();

    Map<String, Object> pendingDeleteOutbox =
        fetchOutboxRow(sessionIdA, versionBeforeComplete + 1L);
    drainOutbox();

    MvcResult activeAfterResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andReturn();

    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.status").value("COMPLETED"))
        .andExpect(jsonPath("$.data.currentCount").value(2))
        .andExpect(jsonPath("$.data.repeatCount").value(2))
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(2))
        .andExpect(jsonPath("$.data.totalBreakMinutes").value(1))
        .andExpect(jsonPath("$.data.totalPausedMinutes").value(0))
        .andExpect(jsonPath("$.data.endedAt").value(completeAt.toString()));

    Map<String, Object> sessionAfterComplete = fetchSessionRow(sessionIdA);
    int outboxCountAfterComplete = countOutboxRows(sessionIdA);

    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "COMPLETE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    JsonNode completeData =
        objectMapper.readTree(completeResult.getResponse().getContentAsString()).path("data");
    assertThat(
            completeData.path("phaseRemainingSeconds").isMissingNode()
                || completeData.path("phaseRemainingSeconds").isNull())
        .isTrue();
    assertThat(
            completeData.path("phaseEndsAt").isMissingNode()
                || completeData.path("phaseEndsAt").isNull())
        .isTrue();
    assertThat(
            objectMapper
                .readTree(activeAfterResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .isNull())
        .isTrue();

    assertThat(sessionAfterComplete.get("status")).isEqualTo("COMPLETED");
    assertThat(toEpochMillis(sessionAfterComplete.get("updated_at")))
        .isEqualTo(completeAt.toEpochMilli());
    List<Map<String, Object>> roundsAfter = fetchRoundRows(sessionIdA);
    assertThat(roundsAfter).hasSize(2);
    assertThat(toEpochMillis(roundsAfter.get(1).get("ended_at")))
        .isEqualTo(BASE_NOW.plusSeconds(180).toEpochMilli());
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeComplete);

    assertThat(pendingDeleteOutbox.get("event_type")).isEqualTo("DELETE_SESSION");
    assertThat(pendingDeleteOutbox.get("status")).isEqualTo("PENDING");
    assertThat(fetchOutboxRow(sessionIdA, versionBeforeComplete + 1L).get("status"))
        .isEqualTo("COMPLETED");
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();

    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionAfterComplete);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountAfterComplete);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-03: FOCUSING·PAUSED·RESTING 상태에서 STOP 요청 시 유효 종료 시각까지 정산해 STOPPED 종료·상세·통계 반영 및 Redis 정리를 완료한다")
  void stopsFocusingPausedAndRestingSessionsAndSettlesIntervalsDetailAndStatistics()
      throws Exception {
    // given
    TestAccount accountFocusing = createActiveAccount();
    TestAccount accountPaused = createActiveAccount();
    TestAccount accountResting = createActiveAccount();
    TestAccount accountB = createActiveAccount();

    clock.set(BASE_NOW);
    String focusingId = startSession(accountFocusing, 2, 1, 2, null);
    String pausedId = startSession(accountPaused, 2, 1, 2, null);
    String restingId = startSession(accountResting, 1, 2, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    clock.set(BASE_NOW.plusSeconds(30));
    mockMvc
        .perform(
            get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountFocusing)))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountResting)))
        .andExpect(status().isOk());

    clock.set(BASE_NOW.plusSeconds(60));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountResting)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("RESTING"));

    clock.set(BASE_NOW.plusSeconds(65));
    updateSessionStatus(accountPaused, pausedId, "PAUSE");
    drainOutbox();

    record StopCase(
        TestAccount account,
        String sessionId,
        String expectedPreviousStatus,
        Instant stopAt,
        int expectedCurrentCount,
        int expectedFocusMinutes,
        int expectedPausedMinutes,
        int expectedBreakMinutes,
        long expectedStatsFocusSeconds) {}

    List<StopCase> cases =
        List.of(
            new StopCase(
                accountFocusing, focusingId, "FOCUSING", BASE_NOW.plusSeconds(75), 0, 1, 0, 0, 75L),
            new StopCase(
                accountPaused, pausedId, "PAUSED", BASE_NOW.plusSeconds(130), 0, 1, 1, 0, 65L),
            new StopCase(
                accountResting, restingId, "RESTING", BASE_NOW.plusSeconds(125), 1, 1, 0, 1, 60L));

    // when
    for (StopCase stopCase : cases) {
      clock.set(stopCase.stopAt().minusSeconds(1));
      MvcResult activeBeforeResult =
          mockMvc
              .perform(
                  get(ACTIVE_SESSION_PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(stopCase.account())))
              .andExpect(status().isOk())
              .andReturn();
      int remainingCyclesBeforeStop =
          objectMapper
              .readTree(activeBeforeResult.getResponse().getContentAsString())
              .path("data")
              .path("session")
              .path("remainingCycles")
              .asInt();

      clock.set(stopCase.stopAt());
      MvcResult stopResult =
          mockMvc
              .perform(
                  patch(STATUS_PATH, stopCase.sessionId())
                      .header(HttpHeaders.AUTHORIZATION, bearer(stopCase.account()))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.previousStatus").value(stopCase.expectedPreviousStatus()))
              .andExpect(jsonPath("$.data.status").value("STOPPED"))
              .andExpect(jsonPath("$.data.action").value("STOP"))
              .andExpect(jsonPath("$.data.remainingCycles").value(remainingCyclesBeforeStop))
              .andReturn();

      JsonNode stopData =
          objectMapper.readTree(stopResult.getResponse().getContentAsString()).path("data");
      assertThat(
              stopData.path("phaseRemainingSeconds").isMissingNode()
                  || stopData.path("phaseRemainingSeconds").isNull())
          .isTrue();
      assertThat(
              stopData.path("phaseEndsAt").isMissingNode() || stopData.path("phaseEndsAt").isNull())
          .isTrue();

      drainOutbox();

      Map<String, Object> sessionAfterStop = fetchSessionRow(stopCase.sessionId());
      List<Map<String, Object>> intervalsAfterStop = fetchIntervalRows(stopCase.sessionId());
      int outboxCountAfterStop = countOutboxRows(stopCase.sessionId());

      assertThat(sessionAfterStop.get("status")).isEqualTo("STOPPED");
      assertThat(toEpochMillis(sessionAfterStop.get("updated_at")))
          .isEqualTo(stopCase.stopAt().toEpochMilli());
      assertThat(intervalsAfterStop.stream().filter(row -> row.get("ended_at") == null).count())
          .isEqualTo(0L);
      assertThat(redisTemplate.hasKey(hashKey(stopCase.sessionId()))).isFalse();

      mockMvc
          .perform(
              get(SESSION_DETAIL_PATH, stopCase.sessionId())
                  .header(HttpHeaders.AUTHORIZATION, bearer(stopCase.account())))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("STOPPED"))
          .andExpect(jsonPath("$.data.currentCount").value(stopCase.expectedCurrentCount()))
          .andExpect(jsonPath("$.data.totalFocusMinutes").value(stopCase.expectedFocusMinutes()))
          .andExpect(jsonPath("$.data.totalPausedMinutes").value(stopCase.expectedPausedMinutes()))
          .andExpect(jsonPath("$.data.totalBreakMinutes").value(stopCase.expectedBreakMinutes()))
          .andExpect(jsonPath("$.data.endedAt").value(stopCase.stopAt().toString()));

      mockMvc
          .perform(
              get(STATISTICS_PATH)
                  .header(HttpHeaders.AUTHORIZATION, bearer(stopCase.account()))
                  .param("period", "DAY")
                  .param("date", "2026-10-13"))
          .andExpect(status().isOk())
          .andExpect(
              jsonPath("$.data.summary.focusSeconds").value(stopCase.expectedStatsFocusSeconds()));

      mockMvc
          .perform(
              patch(STATUS_PATH, stopCase.sessionId())
                  .header(HttpHeaders.AUTHORIZATION, bearer(stopCase.account()))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

      assertThat(fetchSessionRow(stopCase.sessionId())).isEqualTo(sessionAfterStop);
      assertThat(fetchIntervalRows(stopCase.sessionId())).isEqualTo(intervalsAfterStop);
      assertThat(countOutboxRows(stopCase.sessionId())).isEqualTo(outboxCountAfterStop);
    }

    // then
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName("BE-EDGE-03: AWAITING_EXTENSION 상태에서 STOP 요청은 409 INVALID_FOCUS_SESSION_STATE로 거부한다")
  void rejectsStopActionInAwaitingExtensionWithoutMutatingSessionOrIntervals() throws Exception {
    // given
    PreparedSessionFixture fixture = prepareActiveStateFixture("AWAITING_EXTENSION");
    TestAccount accountB = createActiveAccount();
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBefore = fetchSessionRow(fixture.sessionId());
    List<Map<String, Object>> intervalsBefore = fetchIntervalRows(fixture.sessionId());
    int outboxCountBefore = countOutboxRows(fixture.sessionId());
    Map<Object, Object> redisBefore =
        redisTemplate.opsForHash().entries(hashKey(fixture.sessionId()));
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    mockMvc
        .perform(
            patch(STATUS_PATH, fixture.sessionId())
                .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    assertThat(fetchSessionRow(fixture.sessionId())).isEqualTo(sessionBefore);
    assertThat(fetchIntervalRows(fixture.sessionId())).isEqualTo(intervalsBefore);
    assertThat(countOutboxRows(fixture.sessionId())).isEqualTo(outboxCountBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(fixture.sessionId())))
        .isEqualTo(redisBefore);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-04: 휴식 진행 중 RESTING 상태에서 PAUSE 요청은 409 INVALID_FOCUS_SESSION_STATE로 차단하고 구간·접속시각·복구기한·Outbox·Redis를 변경하지 않는다")
  void rejectsPauseDuringActiveRestingWithoutExtendingRecoveryDeadlineOrCreatingPauseInterval()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 1, 2, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);

    clock.set(BASE_NOW.plusSeconds(30));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk());
    clock.set(BASE_NOW.plusSeconds(60));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("RESTING"));
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
    int outboxCountBeforeA = countOutboxRows(sessionIdA);
    Map<Object, Object> redisBeforeA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    Double recoveryScoreBeforeA = redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA);
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    clock.set(BASE_NOW.plusSeconds(90));

    // when
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);
    assertThat(
            fetchIntervalRows(sessionIdA).stream()
                .filter(row -> "PAUSE".equals(row.get("kind")))
                .count())
        .isEqualTo(0L);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEqualTo(redisBeforeA);
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA))
        .isEqualTo(recoveryScoreBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName("BE-EDGE-04: 휴식 종료 경계에서 PAUSE 요청 시 다음 회차 FOCUSING 자동 전환을 먼저 반영한 뒤 PAUSED로 전환한다")
  void advancesBreakToNextRoundFocusingBeforeApplyingPauseAtBreakEndBoundary() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 1, 1, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);

    clock.set(BASE_NOW.plusSeconds(30));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk());
    clock.set(BASE_NOW.plusSeconds(60));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("RESTING"));
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant breakEndBoundary = BASE_NOW.plusSeconds(120);
    clock.set(breakEndBoundary);

    // when
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.previousStatus").value("FOCUSING"))
        .andExpect(jsonPath("$.data.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.action").value("PAUSE"))
        .andExpect(jsonPath("$.data.currentCycle").value(2))
        .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(60));
    drainOutbox();

    // then
    Map<String, Object> sessionAfterA = fetchSessionRow(sessionIdA);
    assertThat(sessionAfterA.get("status")).isEqualTo("PAUSED");
    assertThat(toEpochMillis(sessionAfterA.get("last_seen_at")))
        .isEqualTo(breakEndBoundary.toEpochMilli());
    assertThat(fetchRoundRows(sessionIdA)).hasSize(2);
    assertThat(
            fetchIntervalRows(sessionIdA).stream()
                .filter(row -> "PAUSE".equals(row.get("kind")) && row.get("ended_at") == null)
                .count())
        .isEqualTo(1L);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)).get("last_seen_at"))
        .isEqualTo(Long.toString(breakEndBoundary.toEpochMilli()));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-05: PAUSED 120초 동안 순공 60초·잔여 1440초를 고정하고 RESUME 시 now+1440초 재계산 및 새 FOCUS 구간을 생성한다")
  void freezesFocusTimeDuringPausedAndRecalculatesPhaseEndsAtOnResume() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    clock.set(BASE_NOW);
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant pauseAt = BASE_NOW.plusSeconds(60);
    clock.set(pauseAt);
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(1440));

    clock.set(pauseAt.plusSeconds(60));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1440));

    Instant resumeAt = pauseAt.plusSeconds(120);
    Instant expectedResumedEndsAt = resumeAt.plusSeconds(1440);
    Instant postResumePollAt = resumeAt.plusSeconds(10);

    // when
    clock.set(resumeAt);
    MvcResult pausedActiveResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.status").value("PAUSED"))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1440))
            .andReturn();

    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "RESUME"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.previousStatus").value("PAUSED"))
        .andExpect(jsonPath("$.data.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.action").value("RESUME"))
        .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(1440))
        .andExpect(jsonPath("$.data.phaseEndsAt").value(expectedResumedEndsAt.toString()));

    clock.set(postResumePollAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1430))
        .andExpect(jsonPath("$.data.session.phaseEndsAt").value(expectedResumedEndsAt.toString()));
    drainOutbox();

    // then
    assertThat(
            objectMapper
                .readTree(pausedActiveResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .path("phaseEndsAt")
                .isNull())
        .isTrue();

    List<Map<String, Object>> intervals = fetchIntervalRows(sessionIdA);
    assertThat(intervals).hasSize(3);
    assertThat(intervals.get(0).get("kind")).isEqualTo("FOCUS");
    assertThat(toEpochMillis(intervals.get(0).get("started_at")))
        .isEqualTo(BASE_NOW.toEpochMilli());
    assertThat(toEpochMillis(intervals.get(0).get("ended_at"))).isEqualTo(pauseAt.toEpochMilli());

    assertThat(intervals.get(1).get("kind")).isEqualTo("PAUSE");
    assertThat(toEpochMillis(intervals.get(1).get("started_at"))).isEqualTo(pauseAt.toEpochMilli());
    assertThat(toEpochMillis(intervals.get(1).get("ended_at"))).isEqualTo(resumeAt.toEpochMilli());

    assertThat(intervals.get(2).get("kind")).isEqualTo("FOCUS");
    assertThat(toEpochMillis(intervals.get(2).get("started_at")))
        .isEqualTo(resumeAt.toEpochMilli());
    assertThat(intervals.get(2).get("ended_at")).isNull();

    Map<String, Object> sessionAfterA = fetchSessionRow(sessionIdA);
    long finalVersionA = ((Number) sessionAfterA.get("event_version")).longValue();
    assertThat(toEpochMillis(sessionAfterA.get("last_seen_at")))
        .isEqualTo(postResumePollAt.toEpochMilli());
    assertThat(fetchOutboxRow(sessionIdA, finalVersionA).get("status")).isEqualTo("COMPLETED");
    Map<Object, Object> redisAfterA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(redisAfterA.get("last_seen_at"))
        .isEqualTo(Long.toString(postResumePollAt.toEpochMilli()));
    assertThat(redisAfterA.get("event_version")).isEqualTo(Long.toString(finalVersionA));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-06: COMPLETED 종료 세션에 PAUSE·RESUME·STOP·COMPLETE 요청 시 모두 409로 차단하고 종료 기록·구간·순공·캐시를 변경하지 않는다")
  void rejectsAllFourStatusActionsOnCompletedSessionWithoutMutatingRecordOrReactivatingCache()
      throws Exception {
    // given
    List<String> actions = List.of("PAUSE", "RESUME", "STOP", "COMPLETE");

    // when
    for (String action : actions) {
      clock.set(BASE_NOW);
      TestAccount accountA = createActiveAccount();
      TestAccount accountB = createActiveAccount();
      String sessionIdA = startSession(accountA, 1, 1, 1, null);
      String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
      clock.set(BASE_NOW.plusSeconds(60));
      updateSessionStatus(accountA, sessionIdA, "COMPLETE");
      drainOutbox();

      Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
      List<Map<String, Object>> roundsBeforeA = fetchRoundRows(sessionIdA);
      List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
      int outboxCountBeforeA = countOutboxRows(sessionIdA);
      Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
      Map<Object, Object> controlRedisBeforeB =
          redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

      clock.set(BASE_NOW.plusSeconds(180));
      mockMvc
          .perform(
              patch(STATUS_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("action", action))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

      assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
      assertThat(fetchRoundRows(sessionIdA)).isEqualTo(roundsBeforeA);
      assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);
      assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
      assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
      assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
      assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
      mockMvc
          .perform(
              get(SESSION_DETAIL_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("COMPLETED"))
          .andExpect(jsonPath("$.data.totalFocusMinutes").value(1))
          .andExpect(jsonPath("$.data.endedAt").value(BASE_NOW.plusSeconds(60).toString()));
      assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
      assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
          .isEqualTo(controlRedisBeforeB);
    }

    // then
    assertThat(actions).hasSize(4);
  }

  @Test
  @DisplayName(
      "BE-EDGE-06: STOPPED 종료 세션에 PAUSE·RESUME·STOP·COMPLETE 요청 시 모두 409로 차단하고 종료 기록·구간·순공·캐시를 변경하지 않는다")
  void rejectsAllFourStatusActionsOnStoppedSessionWithoutMutatingRecordOrReactivatingCache()
      throws Exception {
    // given
    List<String> actions = List.of("PAUSE", "RESUME", "STOP", "COMPLETE");

    // when
    for (String action : actions) {
      clock.set(BASE_NOW);
      TestAccount accountA = createActiveAccount();
      TestAccount accountB = createActiveAccount();
      String sessionIdA = startSession(accountA, 2, 1, 2, null);
      String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
      clock.set(BASE_NOW.plusSeconds(70));
      updateSessionStatus(accountA, sessionIdA, "STOP");
      drainOutbox();

      Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
      List<Map<String, Object>> roundsBeforeA = fetchRoundRows(sessionIdA);
      List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
      int outboxCountBeforeA = countOutboxRows(sessionIdA);
      Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
      Map<Object, Object> controlRedisBeforeB =
          redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

      clock.set(BASE_NOW.plusSeconds(190));
      mockMvc
          .perform(
              patch(STATUS_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("action", action))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

      assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionBeforeA);
      assertThat(fetchRoundRows(sessionIdA)).isEqualTo(roundsBeforeA);
      assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);
      assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountBeforeA);
      assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
      assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
      assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
      mockMvc
          .perform(
              get(SESSION_DETAIL_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("STOPPED"))
          .andExpect(jsonPath("$.data.totalFocusMinutes").value(1))
          .andExpect(jsonPath("$.data.endedAt").value(BASE_NOW.plusSeconds(70).toString()));
      assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
      assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
          .isEqualTo(controlRedisBeforeB);
    }

    // then
    assertThat(actions).hasSize(4);
  }

  @Test
  @DisplayName(
      "BE-EDGE-07: 활성 4상태에서 last_seen+299000ms 및 +299999ms(300초 미만) 재접속 시 동일 세션을 복구하고 PAUSE/RESUME 없이 last_seen·Outbox·Redis를 갱신한다")
  void recoversAllFourActiveStatesAt299000MsAnd299999MsWithoutPauseResumeSideEffects()
      throws Exception {
    // given
    List<String> activeStates = List.of("FOCUSING", "PAUSED", "RESTING", "AWAITING_EXTENSION");
    List<Long> offsetsMillis = List.of(299_000L, 299_999L);

    // when
    for (String targetState : activeStates) {
      for (long offsetMillis : offsetsMillis) {
        PreparedSessionFixture fixture =
            "RESTING".equals(targetState)
                ? prepareLongBreakRestingFixture()
                : prepareActiveStateFixture(targetState);
        TestAccount accountB = createActiveAccount();
        String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
        drainOutbox();

        Map<String, Object> sessionBeforeA = fetchSessionRow(fixture.sessionId());
        List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(fixture.sessionId());
        long versionBeforeA = ((Number) sessionBeforeA.get("event_version")).longValue();
        long updatedAtBeforeA = toEpochMillis(sessionBeforeA.get("updated_at"));
        Instant lastSeenBeforeA =
            Instant.ofEpochMilli(toEpochMillis(sessionBeforeA.get("last_seen_at")));
        Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
        Map<Object, Object> controlRedisBeforeB =
            redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

        Instant reconnectAt = lastSeenBeforeA.plusMillis(offsetMillis);
        clock.set(reconnectAt);

        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.serverTime").value(reconnectAt.toString()))
            .andExpect(jsonPath("$.data.session.sessionId").value(fixture.sessionId()))
            .andExpect(jsonPath("$.data.session.status").value(targetState));

        drainOutbox();

        Map<String, Object> sessionAfterA = fetchSessionRow(fixture.sessionId());
        assertThat(sessionAfterA.get("status")).isEqualTo(targetState);
        assertThat(toEpochMillis(sessionAfterA.get("last_seen_at")))
            .isEqualTo(reconnectAt.toEpochMilli());
        assertThat(toEpochMillis(sessionAfterA.get("updated_at"))).isEqualTo(updatedAtBeforeA);
        assertThat(((Number) sessionAfterA.get("event_version")).longValue())
            .isEqualTo(versionBeforeA + 1L);
        assertThat(fetchIntervalRows(fixture.sessionId())).isEqualTo(intervalsBeforeA);
        assertThat(fetchOutboxRow(fixture.sessionId(), versionBeforeA + 1L).get("status"))
            .isEqualTo("COMPLETED");
        Map<Object, Object> redisAfterA =
            redisTemplate.opsForHash().entries(hashKey(fixture.sessionId()));
        assertThat(redisAfterA.get("last_seen_at"))
            .isEqualTo(Long.toString(reconnectAt.toEpochMilli()));
        assertThat(redisAfterA.get("recovery_deadline_at"))
            .isEqualTo(Long.toString(reconnectAt.toEpochMilli() + 300_000L));
        assertThat(redisAfterA.get("event_version")).isEqualTo(Long.toString(versionBeforeA + 1L));
        assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
        assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
            .isEqualTo(controlRedisBeforeB);
      }
    }

    // then
    assertThat(activeStates).hasSize(4);
    assertThat(offsetsMillis).hasSize(2);
  }

  @Test
  @DisplayName(
      "BE-EDGE-07: 사용자 행 잠금 대기 후 실제 잠금 내부 시각이 last_seen+299999ms(300초 미만)이면 동일 세션을 복구하고 잠금 내부 시각으로 last_seen을 갱신한다")
  void verifiesRecoveryDeadlineUsingInLockTimestampAfterRowLockWait() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
    Instant lastSeenBeforeA =
        Instant.ofEpochMilli(toEpochMillis(sessionBeforeA.get("last_seen_at")));
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant preLockTime = lastSeenBeforeA.plusMillis(299_000L);
    Instant inLockTime = lastSeenBeforeA.plusMillis(299_999L);
    clock.set(preLockTime);

    CountDownLatch lockAcquired = new CountDownLatch(1);
    CountDownLatch releaseLock = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);

    // when
    MvcResult activeResult;
    try {
      Future<?> lockHolder =
          executor.submit(
              () ->
                  transactionTemplate.executeWithoutResult(
                      status -> {
                        jdbcTemplate.queryForObject(
                            "SELECT users_id FROM users WHERE users_id = ? FOR UPDATE",
                            String.class,
                            accountA.userId());
                        lockAcquired.countDown();
                        try {
                          assertThat(releaseLock.await(10, TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException interrupted) {
                          Thread.currentThread().interrupt();
                          throw new IllegalStateException(interrupted);
                        }
                      }));
      assertThat(lockAcquired.await(10, TimeUnit.SECONDS)).isTrue();

      Future<MvcResult> activeRequestFuture =
          executor.submit(
              () ->
                  mockMvc
                      .perform(
                          get(ACTIVE_SESSION_PATH)
                              .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
                      .andReturn());

      Thread.sleep(200L);
      clock.set(inLockTime);
      releaseLock.countDown();

      lockHolder.get(10, TimeUnit.SECONDS);
      activeResult = activeRequestFuture.get(10, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }
    drainOutbox();

    // then
    assertThat(activeResult.getResponse().getStatus()).isEqualTo(200);
    JsonNode responseJson = objectMapper.readTree(activeResult.getResponse().getContentAsString());
    assertThat(responseJson.path("data").path("serverTime").asText())
        .isEqualTo(inLockTime.toString());
    assertThat(responseJson.path("data").path("session").path("sessionId").asText())
        .isEqualTo(sessionIdA);
    assertThat(responseJson.path("data").path("session").path("status").asText())
        .isEqualTo("FOCUSING");
    Map<String, Object> sessionAfterA = fetchSessionRow(sessionIdA);
    assertThat(toEpochMillis(sessionAfterA.get("last_seen_at")))
        .isEqualTo(inLockTime.toEpochMilli());
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsBeforeA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)).get("last_seen_at"))
        .isEqualTo(Long.toString(inLockTime.toEpochMilli()));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-08: last_seen까지 완료된 AWAITING_EXTENSION 세션은 스케줄러 미실행 상태에서 +300000·+300001·+301000ms active GET 시 200 null과 COMPLETED 정산·삭제 Outbox·Redis 정리를 수행한다")
  void expiresAwaitingExtensionAsCompletedAt300000Ms300001MsAnd301000MsWithoutScheduler()
      throws Exception {
    // given
    List<Long> expiredOffsetsMillis = List.of(300_000L, 300_001L, 301_000L);

    // when
    for (long offsetMillis : expiredOffsetsMillis) {
      PreparedSessionFixture fixture = prepareActiveStateFixture("AWAITING_EXTENSION");
      TestAccount accountB = createActiveAccount();
      String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
      drainOutbox();

      Map<String, Object> sessionBeforeA = fetchSessionRow(fixture.sessionId());
      long versionBeforeA = ((Number) sessionBeforeA.get("event_version")).longValue();
      Instant lastSeenAt = Instant.ofEpochMilli(toEpochMillis(sessionBeforeA.get("last_seen_at")));
      Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
      Map<Object, Object> controlRedisBeforeB =
          redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

      clock.set(lastSeenAt.plusMillis(offsetMillis));
      MvcResult activeResult =
          mockMvc
              .perform(
                  get(ACTIVE_SESSION_PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(fixture.account())))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.serverTime").doesNotExist())
              .andReturn();

      JsonNode dataNode =
          objectMapper.readTree(activeResult.getResponse().getContentAsString()).path("data");
      assertThat(dataNode.has("session")).isTrue();
      assertThat(dataNode.path("session").isNull()).isTrue();

      Map<String, Object> pendingDeleteOutbox =
          fetchOutboxRow(fixture.sessionId(), versionBeforeA + 1L);
      assertThat(pendingDeleteOutbox.get("event_type")).isEqualTo("DELETE_SESSION");
      assertThat(pendingDeleteOutbox.get("status")).isEqualTo("PENDING");

      drainOutbox();

      Map<String, Object> sessionAfterA = fetchSessionRow(fixture.sessionId());
      assertThat(sessionAfterA.get("status")).isEqualTo("COMPLETED");
      assertThat(toEpochMillis(sessionAfterA.get("updated_at")))
          .isEqualTo(lastSeenAt.toEpochMilli());
      assertThat(toEpochMillis(sessionAfterA.get("last_seen_at")))
          .isEqualTo(lastSeenAt.toEpochMilli());
      assertThat(fetchOutboxRow(fixture.sessionId(), versionBeforeA + 1L).get("status"))
          .isEqualTo("COMPLETED");
      assertThat(redisTemplate.hasKey(hashKey(fixture.sessionId()))).isFalse();
      assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, fixture.sessionId()))
          .isNull();
      assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
      assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
          .isEqualTo(controlRedisBeforeB);
    }

    // then
    assertThat(expiredOffsetsMillis).hasSize(3);
  }

  @Test
  @DisplayName(
      "BE-EDGE-08: 미완료 세션은 +300000·+300001·+301000ms active GET 시 200 null과 STOPPED 정산으로 미복구 시간·완료 표시·후속 회차를 제외하고 삭제 Outbox·Redis를 정리한다")
  void
      expiresIncompleteSessionAsStoppedAt300000Ms300001MsAnd301000MsExcludingUnrecoveredTimeAndFutureRounds()
          throws Exception {
    // given
    List<Long> expiredOffsetsMillis = List.of(300_000L, 300_001L, 301_000L);

    // when
    for (long offsetMillis : expiredOffsetsMillis) {
      clock.set(BASE_NOW);
      TestAccount accountA = createActiveAccount();
      TestAccount accountB = createActiveAccount();
      String sessionIdA = startSession(accountA, 1, 1, 2, null);
      String controlSessionIdB = startSession(accountB, 25, 5, 2, null);

      Instant lastSeenAt = BASE_NOW.plusSeconds(30);
      clock.set(lastSeenAt);
      mockMvc
          .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.session.status").value("FOCUSING"));
      drainOutbox();

      Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
      long versionBeforeA = ((Number) sessionBeforeA.get("event_version")).longValue();
      Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
      Map<Object, Object> controlRedisBeforeB =
          redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

      clock.set(lastSeenAt.plusMillis(offsetMillis));
      MvcResult activeResult =
          mockMvc
              .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.serverTime").doesNotExist())
              .andReturn();

      JsonNode dataNode =
          objectMapper.readTree(activeResult.getResponse().getContentAsString()).path("data");
      assertThat(dataNode.has("session")).isTrue();
      assertThat(dataNode.path("session").isNull()).isTrue();

      Map<String, Object> pendingDeleteOutbox = fetchOutboxRow(sessionIdA, versionBeforeA + 1L);
      assertThat(pendingDeleteOutbox.get("event_type")).isEqualTo("DELETE_SESSION");
      assertThat(pendingDeleteOutbox.get("status")).isEqualTo("PENDING");

      drainOutbox();

      Map<String, Object> sessionAfterA = fetchSessionRow(sessionIdA);
      List<Map<String, Object>> roundsAfterA = fetchRoundRows(sessionIdA);
      List<Map<String, Object>> intervalsAfterA = fetchIntervalRows(sessionIdA);

      assertThat(sessionAfterA.get("status")).isEqualTo("STOPPED");
      assertThat(toEpochMillis(sessionAfterA.get("updated_at")))
          .isEqualTo(lastSeenAt.toEpochMilli());
      assertThat(roundsAfterA).hasSize(1);
      assertThat(roundsAfterA.get(0).get("focus_completed_at")).isNull();
      assertThat(toEpochMillis(roundsAfterA.get(0).get("ended_at")))
          .isEqualTo(lastSeenAt.toEpochMilli());
      assertThat(intervalsAfterA).hasSize(1);
      assertThat(intervalsAfterA.get(0).get("kind")).isEqualTo("FOCUS");
      assertThat(toEpochMillis(intervalsAfterA.get(0).get("started_at")))
          .isEqualTo(BASE_NOW.toEpochMilli());
      assertThat(toEpochMillis(intervalsAfterA.get(0).get("ended_at")))
          .isEqualTo(lastSeenAt.toEpochMilli());

      mockMvc
          .perform(
              get(SESSION_DETAIL_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("STOPPED"))
          .andExpect(jsonPath("$.data.currentCount").value(0))
          .andExpect(jsonPath("$.data.totalFocusMinutes").value(0))
          .andExpect(jsonPath("$.data.endedAt").value(lastSeenAt.toString()));

      mockMvc
          .perform(
              get(STATISTICS_PATH)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                  .param("period", "DAY")
                  .param("date", "2026-10-13"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.summary.focusSeconds").value(30L));

      assertThat(fetchOutboxRow(sessionIdA, versionBeforeA + 1L).get("status"))
          .isEqualTo("COMPLETED");
      assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
      assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
      assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
          .isEqualTo(controlRedisBeforeB);
    }

    // then
    assertThat(expiredOffsetsMillis).hasSize(3);
  }

  @Test
  @DisplayName(
      "BE-EDGE-09: Redis 장애 주입 상태에서 PAUSE 요청은 200·원자 커밋을 유지하고 5·10·20초 지수 백오프 재시도 후 Redis 복구 시 최종 동기화한다")
  void commitsPauseAtomicallyAndRetriesOutboxWithExponentialBackoffThenSyncsAfterRedisRecovery()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    doThrow(new RedisConnectionFailureException("simulated redis failure"))
        .when(redisClient)
        .syncSession(eq(sessionIdA), any(), anyLong(), any());

    Instant pauseAt = BASE_NOW.plusSeconds(30);
    clock.set(pauseAt);

    // when
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.status").value("PAUSED"));

    Map<String, Object> sessionAfterPause = fetchSessionRow(sessionIdA);
    Map<String, Object> outboxInitial = fetchOutboxDetailRow(sessionIdA, 2L);

    List<FocusSessionOutboxClaim> firstClaims = claimService.claimBatch();
    assertThat(firstClaims).hasSize(1);
    Map<String, Object> claimedRow = fetchOutboxDetailRow(sessionIdA, 2L);
    assertThat(claimedRow.get("status")).isEqualTo("PROCESSING");
    assertThat(toEpochMillis(claimedRow.get("lease_until")))
        .isEqualTo(pauseAt.plusSeconds(30).toEpochMilli());
    try {
      deliveryService.deliver(firstClaims.get(0));
    } catch (RuntimeException exception) {
      retryService.recordFailure(firstClaims.get(0), exception.getClass().getSimpleName());
    }

    Map<String, Object> afterFail1 = fetchOutboxDetailRow(sessionIdA, 2L);
    clock.set(pauseAt.plusSeconds(4));
    assertThat(claimService.claimBatch()).isEmpty();

    Instant attempt2At = pauseAt.plusSeconds(5);
    clock.set(attempt2At);
    runOutboxWorkerOnce();
    Map<String, Object> afterFail2 = fetchOutboxDetailRow(sessionIdA, 2L);

    Instant attempt3At = attempt2At.plusSeconds(10);
    clock.set(attempt3At);
    runOutboxWorkerOnce();
    Map<String, Object> afterFail3 = fetchOutboxDetailRow(sessionIdA, 2L);

    reset(redisClient);
    Instant recoveryAt = attempt3At.plusSeconds(20);
    clock.set(recoveryAt);
    runOutboxWorkerOnce();

    // then
    assertThat(sessionAfterPause.get("status")).isEqualTo("PAUSED");
    assertThat(toEpochMillis(sessionAfterPause.get("last_seen_at")))
        .isEqualTo(pauseAt.toEpochMilli());
    assertThat(((Number) sessionAfterPause.get("event_version")).longValue()).isEqualTo(2L);

    assertThat(outboxInitial.get("status")).isEqualTo("PENDING");
    assertThat(((Number) outboxInitial.get("retry_count")).intValue()).isEqualTo(0);

    assertThat(afterFail1.get("status")).isEqualTo("PENDING");
    assertThat(((Number) afterFail1.get("retry_count")).intValue()).isEqualTo(1);
    assertThat(toEpochMillis(afterFail1.get("next_retry_at")))
        .isEqualTo(pauseAt.plusSeconds(5).toEpochMilli());

    assertThat(afterFail2.get("status")).isEqualTo("PENDING");
    assertThat(((Number) afterFail2.get("retry_count")).intValue()).isEqualTo(2);
    assertThat(toEpochMillis(afterFail2.get("next_retry_at")))
        .isEqualTo(attempt2At.plusSeconds(10).toEpochMilli());

    assertThat(afterFail3.get("status")).isEqualTo("PENDING");
    assertThat(((Number) afterFail3.get("retry_count")).intValue()).isEqualTo(3);
    assertThat(toEpochMillis(afterFail3.get("next_retry_at")))
        .isEqualTo(attempt3At.plusSeconds(20).toEpochMilli());

    Map<String, Object> completedOutbox = fetchOutboxDetailRow(sessionIdA, 2L);
    assertThat(completedOutbox.get("status")).isEqualTo("COMPLETED");
    assertThat(completedOutbox.get("processed_at")).isNotNull();
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(sessionAfterPause);
    Map<Object, Object> redisAfterRecovery =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(redisAfterRecovery.get("last_seen_at"))
        .isEqualTo(Long.toString(pauseAt.toEpochMilli()));
    assertThat(redisAfterRecovery.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(pauseAt.toEpochMilli() + 300_000L));
    assertThat(redisAfterRecovery.get("event_version")).isEqualTo("2");
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-09: Redis 전달이 6회 연속 실패하면 5·10·20·40·80초 백오프 후 retry_count=6 FAILED로 전환되고 세션 종료 후에도 부활시키지 않는다")
  void transitionsOutboxToFailedAfterSixConsecutiveRedisFailuresAndDoesNotResurrectEndedSession()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    doThrow(new RedisConnectionFailureException("persistent redis failure"))
        .when(redisClient)
        .syncSession(eq(sessionIdA), any(), anyLong(), any());

    Instant currentTime = BASE_NOW.plusSeconds(30);
    clock.set(currentTime);
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk());

    // when
    long[] expectedDelaysSeconds = {5L, 10L, 20L, 40L, 80L};
    for (int attempt = 1; attempt <= 6; attempt++) {
      clock.set(currentTime);
      runOutboxWorkerOnce();
      Map<String, Object> row = fetchOutboxDetailRow(sessionIdA, 2L);
      assertThat(((Number) row.get("retry_count")).intValue()).isEqualTo(attempt);
      if (attempt < 6) {
        long delay = expectedDelaysSeconds[attempt - 1];
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(toEpochMillis(row.get("next_retry_at")))
            .isEqualTo(currentTime.plusSeconds(delay).toEpochMilli());
        currentTime = currentTime.plusSeconds(delay);
      } else {
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("last_error")).isEqualTo("RedisConnectionFailureException");
      }
    }

    clock.set(currentTime.plusSeconds(120));
    assertThat(claimService.claimBatch()).isEmpty();

    reset(redisClient);
    clock.set(BASE_NOW.plusSeconds(200));
    updateSessionStatus(accountA, sessionIdA, "STOP");
    drainOutbox();

    // then
    Scheduled scheduled =
        FocusSessionOutboxScheduler.class
            .getDeclaredMethod("processOutbox")
            .getAnnotation(Scheduled.class);
    assertThat(scheduled).isNotNull();
    assertThat(scheduled.fixedDelay()).isEqualTo(5000L);
    assertThat(fetchSessionRow(sessionIdA).get("status")).isEqualTo("STOPPED");
    assertThat(fetchOutboxDetailRow(sessionIdA, 2L).get("status")).isEqualTo("FAILED");
    assertThat(fetchOutboxDetailRow(sessionIdA, 3L).get("status")).isEqualTo("COMPLETED");
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-10: 종료(v2) 완료 후 오래된 활성 이벤트(v1)가 중복·역순 전달되어도 완료 처리만 하고 종료 Hash·두 ZSET을 재생성하지 않는다")
  void preventsStaleOutboxAndReverseOrderEventsFromRecreatingEndedSessionInRedis()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    clock.set(BASE_NOW.plusSeconds(60));
    updateSessionStatus(accountA, sessionIdA, "STOP");
    drainOutbox();

    Map<String, Object> stoppedSessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(redisTemplate.opsForValue().get(versionKey(sessionIdA))).isEqualTo("2");

    jdbcTemplate.update(
        "UPDATE focus_session_outbox SET status = 'PENDING', claim_token = NULL, "
            + "lease_until = NULL, processed_at = NULL WHERE session_id = ? AND event_version = 1",
        sessionIdA);

    // when
    runOutboxWorkerOnce();
    boolean staleReverseSyncApplied =
        redisClient.syncSession(sessionIdA, accountA.userId(), BASE_NOW.toEpochMilli(), "1");

    // then
    assertThat(staleReverseSyncApplied).isFalse();
    assertThat(fetchOutboxDetailRow(sessionIdA, 1L).get("status")).isEqualTo("COMPLETED");
    assertThat(fetchOutboxDetailRow(sessionIdA, 2L).get("status")).isEqualTo("COMPLETED");
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForValue().get(versionKey(sessionIdA))).isEqualTo("2");
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(stoppedSessionBeforeA);

    mockMvc
        .perform(
            get(STATISTICS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("period", "DAY")
                .param("date", "2026-10-13"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.summary.focusSeconds").value(60L));

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-10: Redis 반영 성공 후 Outbox 완료 기록 실패 시 lease 만료 후 재실행하면 멱등하게 완료 처리되고 종료 상태와 캐시 삭제를 유지한다")
  void
      completesIdempotentlyWhenRedisSucceedsBeforeCompletionRecordFailureAndWorkerRetriesAfterLeaseExpiry()
          throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Instant stopAt = BASE_NOW.plusSeconds(60);
    clock.set(stopAt);
    updateSessionStatus(accountA, sessionIdA, "STOP");

    Map<String, Object> stoppedSessionBeforeA = fetchSessionRow(sessionIdA);
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    List<FocusSessionOutboxClaim> claims = claimService.claimBatch();
    assertThat(claims).hasSize(1);
    boolean firstDeleteApplied = redisClient.deleteSession(sessionIdA, "2");
    assertThat(firstDeleteApplied).isTrue();
    assertThat(fetchOutboxDetailRow(sessionIdA, 2L).get("status")).isEqualTo("PROCESSING");

    // when
    clock.set(stopAt.plusSeconds(31));
    runOutboxWorkerOnce();

    // then
    assertThat(fetchOutboxDetailRow(sessionIdA, 2L).get("status")).isEqualTo("COMPLETED");
    assertThat(fetchOutboxDetailRow(sessionIdA, 2L).get("processed_at")).isNotNull();
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForValue().get(versionKey(sessionIdA))).isEqualTo("2");
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(stoppedSessionBeforeA);
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName("BE-EDGE-10: 53비트 부동소수점 정밀도를 초과하는 큰 BIGINT 버전도 10진 문자열 Lua 원자 비교로 오래된 이벤트를 차단한다")
  void comparesLargeBigIntVersionsBeyondDoublePrecisionAsDecimalStringsInRedisLua() {
    // given
    String sessionId = "session_" + java.util.UUID.randomUUID().toString().replace("-", "");
    String userId = "user_" + java.util.UUID.randomUUID();
    long lastSeenMillis = BASE_NOW.toEpochMilli();
    String twoPow53 = "9007199254740992";
    String twoPow53PlusOne = "9007199254740993";
    String longMaxMinusOne = "9223372036854775806";
    String longMax = Long.toString(Long.MAX_VALUE);

    // when
    boolean initialSync = redisClient.syncSession(sessionId, userId, lastSeenMillis, twoPow53);
    boolean newerDelete = redisClient.deleteSession(sessionId, twoPow53PlusOne);
    boolean staleSyncAfterDelete =
        redisClient.syncSession(sessionId, userId, lastSeenMillis, twoPow53);
    boolean maxVersionSync =
        redisClient.syncSession(sessionId, userId, lastSeenMillis + 1000L, longMax);
    boolean staleDeleteBelowMax = redisClient.deleteSession(sessionId, longMaxMinusOne);

    // then
    try {
      assertThat(initialSync).isTrue();
      assertThat(newerDelete).isTrue();
      assertThat(staleSyncAfterDelete).isFalse();
      assertThat(maxVersionSync).isTrue();
      assertThat(staleDeleteBelowMax).isFalse();
      assertThat(redisTemplate.opsForValue().get(versionKey(sessionId))).isEqualTo(longMax);
      assertThat(redisTemplate.opsForHash().entries(hashKey(sessionId)).get("event_version"))
          .isEqualTo(longMax);
      assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionId))
          .isEqualTo((double) (lastSeenMillis + 1000L + 300_000L));
    } finally {
      redisTemplate.delete(List.of(hashKey(sessionId), versionKey(sessionId)));
      redisTemplate.opsForZSet().remove(RECOVERY_DEADLINES, sessionId);
      redisTemplate.opsForZSet().remove(DISCONNECT_DEADLINES, sessionId);
    }
  }

  @Test
  @DisplayName(
      "BE-EDGE-11: 동시 PAUSE/PAUSE 및 STOP/STOP 요청은 각각 단일 200과 409 INVALID_FOCUS_SESSION_STATE로 직렬화되고 열린 구간 1개 이하·시간 중복 0을 유지한다")
  void allowsSingleSuccessAndRejectsDuplicateOnConcurrentPausePauseAndStopStop() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountPause = createActiveAccount();
    TestAccount accountStop = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String pauseSessionId = startSession(accountPause, 25, 5, 2, null);
    String stopSessionId = startSession(accountStop, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    clock.set(BASE_NOW.plusSeconds(60));

    // when
    List<StartOutcome> pauseOutcomes =
        runConcurrentStatusActions(accountPause, pauseSessionId, "PAUSE", "PAUSE");
    List<StartOutcome> stopOutcomes =
        runConcurrentStatusActions(accountStop, stopSessionId, "STOP", "STOP");
    drainOutbox();

    // then
    assertThat(pauseOutcomes.stream().filter(outcome -> outcome.status() == 200).count())
        .isEqualTo(1L);
    assertThat(
            pauseOutcomes.stream()
                .filter(
                    outcome ->
                        outcome.status() == 409
                            && "INVALID_FOCUS_SESSION_STATE".equals(outcome.errorCode()))
                .count())
        .isEqualTo(1L);

    Map<String, Object> pauseSessionRow = fetchSessionRow(pauseSessionId);
    List<Map<String, Object>> pauseIntervals = fetchIntervalRows(pauseSessionId);
    assertThat(pauseSessionRow.get("status")).isEqualTo("PAUSED");
    assertThat(((Number) pauseSessionRow.get("event_version")).longValue()).isEqualTo(2L);
    assertThat(pauseIntervals.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(1L);
    assertIntervalsNonOverlapping(pauseIntervals);
    assertThat(redisTemplate.opsForValue().get(versionKey(pauseSessionId))).isEqualTo("2");

    assertThat(stopOutcomes.stream().filter(outcome -> outcome.status() == 200).count())
        .isEqualTo(1L);
    assertThat(
            stopOutcomes.stream()
                .filter(
                    outcome ->
                        outcome.status() == 409
                            && "INVALID_FOCUS_SESSION_STATE".equals(outcome.errorCode()))
                .count())
        .isEqualTo(1L);

    Map<String, Object> stopSessionRow = fetchSessionRow(stopSessionId);
    List<Map<String, Object>> stopIntervals = fetchIntervalRows(stopSessionId);
    assertThat(stopSessionRow.get("status")).isEqualTo("STOPPED");
    assertThat(((Number) stopSessionRow.get("event_version")).longValue()).isEqualTo(2L);
    assertThat(stopIntervals.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(0L);
    assertIntervalsNonOverlapping(stopIntervals);
    assertThat(redisTemplate.hasKey(hashKey(stopSessionId))).isFalse();

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-11: PAUSE/STOP 조합은 잠금 순서가 PAUSE→STOP이면 200/200, STOP→PAUSE이면 200/409를 반환하고 동시 경합에서도 열린 구간 0·시간 중복 0·Redis 정리를 보장한다")
  void verifiesPauseStopLockOrderOutcomesAndConcurrentConsistency() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountPauseFirst = createActiveAccount();
    TestAccount accountStopFirst = createActiveAccount();
    TestAccount accountRace = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String pauseFirstId = startSession(accountPauseFirst, 25, 5, 2, null);
    String stopFirstId = startSession(accountStopFirst, 25, 5, 2, null);
    String raceId = startSession(accountRace, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    clock.set(BASE_NOW.plusSeconds(60));

    // when
    mockMvc
        .perform(
            patch(STATUS_PATH, pauseFirstId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountPauseFirst))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PAUSED"));
    mockMvc
        .perform(
            patch(STATUS_PATH, pauseFirstId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountPauseFirst))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.previousStatus").value("PAUSED"))
        .andExpect(jsonPath("$.data.status").value("STOPPED"));

    mockMvc
        .perform(
            patch(STATUS_PATH, stopFirstId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountStopFirst))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("STOPPED"));
    mockMvc
        .perform(
            patch(STATUS_PATH, stopFirstId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountStopFirst))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    List<StartOutcome> raceOutcomes =
        runConcurrentStatusActions(accountRace, raceId, "PAUSE", "STOP");
    drainOutbox();

    // then
    long raceSuccessCount =
        raceOutcomes.stream().filter(outcome -> outcome.status() == 200).count();
    long raceConflictCount =
        raceOutcomes.stream()
            .filter(
                outcome ->
                    outcome.status() == 409
                        && "INVALID_FOCUS_SESSION_STATE".equals(outcome.errorCode()))
            .count();
    assertThat(
            (raceSuccessCount == 2L && raceConflictCount == 0L)
                || (raceSuccessCount == 1L && raceConflictCount == 1L))
        .isTrue();

    for (String endedId : List.of(pauseFirstId, stopFirstId, raceId)) {
      List<Map<String, Object>> intervals = fetchIntervalRows(endedId);
      assertThat(fetchSessionRow(endedId).get("status")).isEqualTo("STOPPED");
      assertThat(intervals.stream().filter(row -> row.get("ended_at") == null).count())
          .isEqualTo(0L);
      assertIntervalsNonOverlapping(intervals);
      assertThat(redisTemplate.hasKey(hashKey(endedId))).isFalse();
    }

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-19: 생성·active GET·To-do 연결·연장에서 Outbox INSERT 실패 시 500 INTERNAL_SERVER_ERROR를 반환하고 DB 변경을 모두 롤백하며 Redis를 선반영하지 않는다")
  void rollsBackCreateActiveLinkAndExtendWhenOutboxInsertFails() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountCreate = createActiveAccount();
    TestAccount accountActive = createActiveAccount();
    TestAccount accountLink = createActiveAccount();
    PreparedSessionFixture extendFixture = prepareActiveStateFixture("AWAITING_EXTENSION");

    clock.set(BASE_NOW);
    TestAccount accountB = createActiveAccount();
    String activeId = startSession(accountActive, 25, 5, 2, null);
    String linkId = startSession(accountLink, 25, 5, 2, null);
    long todoId = createTodo(accountLink.userId(), "롤백 대상 할 일");
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> activeBefore = fetchSessionRow(activeId);
    int activeOutboxBefore = countOutboxRows(activeId);
    Map<Object, Object> activeRedisBefore = redisTemplate.opsForHash().entries(hashKey(activeId));

    Map<String, Object> linkBefore = fetchSessionRow(linkId);
    int linkOutboxBefore = countOutboxRows(linkId);
    Map<Object, Object> linkRedisBefore = redisTemplate.opsForHash().entries(hashKey(linkId));

    Map<String, Object> extendBefore = fetchSessionRow(extendFixture.sessionId());
    List<Map<String, Object>> extendRoundsBefore = fetchRoundRows(extendFixture.sessionId());
    List<Map<String, Object>> extendIntervalsBefore = fetchIntervalRows(extendFixture.sessionId());
    int extendOutboxBefore = countOutboxRows(extendFixture.sessionId());
    Map<Object, Object> extendRedisBefore =
        redisTemplate.opsForHash().entries(hashKey(extendFixture.sessionId()));

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    doThrow(new DataAccessResourceFailureException("simulated outbox insert failure"))
        .when(outboxPublisher)
        .publish(any(), any());

    clock.set(BASE_NOW.plusSeconds(80));

    // when
    mockMvc
        .perform(
            post(FOCUS_SESSIONS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountCreate))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("focusMinutes", 25, "breakMinutes", 5, "repeatCount", 2))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountActive)))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    mockMvc
        .perform(
            patch(LINK_TODO_PATH, linkId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountLink))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", todoId))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    mockMvc
        .perform(
            post(EXTENSION_PATH, extendFixture.sessionId())
                .header(HttpHeaders.AUTHORIZATION, bearer(extendFixture.account()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    // then
    assertThat(countSessionsByUserId(accountCreate.userId())).isEqualTo(0);

    assertThat(fetchSessionRow(activeId)).isEqualTo(activeBefore);
    assertThat(countOutboxRows(activeId)).isEqualTo(activeOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(activeId))).isEqualTo(activeRedisBefore);

    assertThat(fetchSessionRow(linkId)).isEqualTo(linkBefore);
    assertThat(countOutboxRows(linkId)).isEqualTo(linkOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(linkId))).isEqualTo(linkRedisBefore);

    assertThat(fetchSessionRow(extendFixture.sessionId())).isEqualTo(extendBefore);
    assertThat(fetchRoundRows(extendFixture.sessionId())).isEqualTo(extendRoundsBefore);
    assertThat(fetchIntervalRows(extendFixture.sessionId())).isEqualTo(extendIntervalsBefore);
    assertThat(countOutboxRows(extendFixture.sessionId())).isEqualTo(extendOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(extendFixture.sessionId())))
        .isEqualTo(extendRedisBefore);

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-19: 상태 변경(PAUSE) 및 종료 삭제(STOP)에서 Outbox INSERT 실패 시 500을 반환하고 세션·구간·버전·Outbox·Redis를 모두 롤백 유지한다")
  void rollsBackStatusChangeAndTerminalDeleteEventWhenOutboxInsertFails() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountPause = createActiveAccount();
    TestAccount accountStop = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String pauseId = startSession(accountPause, 25, 5, 2, null);
    String stopId = startSession(accountStop, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> pauseBefore = fetchSessionRow(pauseId);
    List<Map<String, Object>> pauseIntervalsBefore = fetchIntervalRows(pauseId);
    int pauseOutboxBefore = countOutboxRows(pauseId);
    Map<Object, Object> pauseRedisBefore = redisTemplate.opsForHash().entries(hashKey(pauseId));

    Map<String, Object> stopBefore = fetchSessionRow(stopId);
    List<Map<String, Object>> stopRoundsBefore = fetchRoundRows(stopId);
    List<Map<String, Object>> stopIntervalsBefore = fetchIntervalRows(stopId);
    int stopOutboxBefore = countOutboxRows(stopId);
    Map<Object, Object> stopRedisBefore = redisTemplate.opsForHash().entries(hashKey(stopId));

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    doThrow(new DataAccessResourceFailureException("simulated outbox commit failure"))
        .when(outboxPublisher)
        .publish(any(), any());

    clock.set(BASE_NOW.plusSeconds(60));

    // when
    mockMvc
        .perform(
            patch(STATUS_PATH, pauseId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountPause))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    mockMvc
        .perform(
            patch(STATUS_PATH, stopId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountStop))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    // then
    assertThat(fetchSessionRow(pauseId)).isEqualTo(pauseBefore);
    assertThat(fetchIntervalRows(pauseId)).isEqualTo(pauseIntervalsBefore);
    assertThat(countOutboxRows(pauseId)).isEqualTo(pauseOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(pauseId))).isEqualTo(pauseRedisBefore);

    assertThat(fetchSessionRow(stopId)).isEqualTo(stopBefore);
    assertThat(fetchRoundRows(stopId)).isEqualTo(stopRoundsBefore);
    assertThat(fetchIntervalRows(stopId)).isEqualTo(stopIntervalsBefore);
    assertThat(countOutboxRows(stopId)).isEqualTo(stopOutboxBefore);
    assertThat(redisTemplate.opsForHash().entries(hashKey(stopId))).isEqualTo(stopRedisBefore);

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-19: 만료 자동 정산 중 Outbox INSERT 실패 시 500을 반환해 정산을 보류하고 복구 기한을 연장하지 않으며 복구 후 재조회 시 정상 정산한다")
  void defersExpiredAutoSettlementWithoutExtendingRecoveryDeadlineWhenOutboxInsertFails()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> sessionBeforeA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> intervalsBeforeA = fetchIntervalRows(sessionIdA);
    int outboxCountBeforeA = countOutboxRows(sessionIdA);
    Map<Object, Object> redisBeforeA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    doThrow(new DataAccessResourceFailureException("simulated delete outbox failure"))
        .when(outboxPublisher)
        .publish(any(), any());

    Instant expiredAt = BASE_NOW.plusSeconds(300);
    clock.set(expiredAt);

    // when
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    Map<String, Object> sessionAfterFailureA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> intervalsAfterFailureA = fetchIntervalRows(sessionIdA);
    int outboxAfterFailureA = countOutboxRows(sessionIdA);
    Map<Object, Object> redisAfterFailureA =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));

    reset(outboxPublisher);
    MvcResult recoveredResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andReturn();
    drainOutbox();

    // then
    assertThat(sessionAfterFailureA).isEqualTo(sessionBeforeA);
    assertThat(intervalsAfterFailureA).isEqualTo(intervalsBeforeA);
    assertThat(outboxAfterFailureA).isEqualTo(outboxCountBeforeA);
    assertThat(redisAfterFailureA).isEqualTo(redisBeforeA);

    assertThat(
            objectMapper
                .readTree(recoveredResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .isNull())
        .isTrue();
    assertThat(fetchSessionRow(sessionIdA).get("status")).isEqualTo("STOPPED");
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-24: break=0·repeat=2 세션은 지연 조회 시 BREAK 없이 예정 경계 시각으로 다음 회차 및 AWAITING_EXTENSION으로 전환하며 시간을 부풀리지 않는다")
  void advancesZeroBreakSessionAcrossScheduledBoundariesWithoutBreakOrTimeInflation()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountMid = createActiveAccount();
    TestAccount accountEnd = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String midSessionId = startSession(accountMid, 1, 0, 2, null);
    String endSessionId = startSession(accountEnd, 1, 0, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    Instant midPollAt = BASE_NOW.plusSeconds(90);
    clock.set(midPollAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountMid)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.currentCycle").value(2))
        .andExpect(jsonPath("$.data.session.totalCycles").value(2))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(1))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(30))
        .andExpect(
            jsonPath("$.data.session.phaseEndsAt").value(BASE_NOW.plusSeconds(120).toString()));

    Instant endPollAt = BASE_NOW.plusSeconds(150);
    clock.set(endPollAt);
    MvcResult endResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountEnd)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.currentCycle").value(2))
            .andExpect(jsonPath("$.data.session.totalCycles").value(2))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();
    drainOutbox();

    // then
    assertThat(
            objectMapper
                .readTree(endResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .path("phaseEndsAt")
                .isNull())
        .isTrue();

    List<Map<String, Object>> midIntervals = fetchIntervalRows(midSessionId);
    assertThat(fetchRoundRows(midSessionId)).hasSize(2);
    assertThat(midIntervals).hasSize(2);
    assertThat(midIntervals.stream().filter(row -> "BREAK".equals(row.get("kind"))).count())
        .isEqualTo(0L);
    assertThat(toEpochMillis(midIntervals.get(0).get("ended_at")))
        .isEqualTo(BASE_NOW.plusSeconds(60).toEpochMilli());
    assertThat(toEpochMillis(midIntervals.get(1).get("started_at")))
        .isEqualTo(BASE_NOW.plusSeconds(60).toEpochMilli());
    assertThat(midIntervals.get(1).get("ended_at")).isNull();
    assertIntervalsNonOverlapping(midIntervals);

    List<Map<String, Object>> endIntervals = fetchIntervalRows(endSessionId);
    assertThat(fetchRoundRows(endSessionId)).hasSize(2);
    assertThat(endIntervals).hasSize(2);
    assertThat(endIntervals.stream().filter(row -> "BREAK".equals(row.get("kind"))).count())
        .isEqualTo(0L);
    assertThat(endIntervals.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(0L);
    assertThat(toEpochMillis(endIntervals.get(0).get("ended_at")))
        .isEqualTo(BASE_NOW.plusSeconds(60).toEpochMilli());
    assertThat(toEpochMillis(endIntervals.get(1).get("started_at")))
        .isEqualTo(BASE_NOW.plusSeconds(60).toEpochMilli());
    assertThat(toEpochMillis(endIntervals.get(1).get("ended_at")))
        .isEqualTo(BASE_NOW.plusSeconds(120).toEpochMilli());
    assertIntervalsNonOverlapping(endIntervals);

    assertThat(redisTemplate.opsForHash().entries(hashKey(endSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(endPollAt.toEpochMilli()));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-24: focus=1·break=1·repeat=3 세션은 다중 단계 지연 조회 시 예정 경계로 순차 전환하고 실제 시작한 회차만 생성하며 마지막 집중 후 휴식 없이 대기한다")
  void advancesMultiPhaseSessionAcrossScheduledBoundariesCreatingOnlyStartedRounds()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 1, 1, 3, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    Instant firstDelayedPollAt = BASE_NOW.plusSeconds(150);
    clock.set(firstDelayedPollAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"))
        .andExpect(jsonPath("$.data.session.currentCycle").value(2))
        .andExpect(jsonPath("$.data.session.totalCycles").value(3))
        .andExpect(jsonPath("$.data.session.remainingCycles").value(2))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(30))
        .andExpect(
            jsonPath("$.data.session.phaseEndsAt").value(BASE_NOW.plusSeconds(180).toString()));

    List<Map<String, Object>> roundsAfterFirstPoll = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalsAfterFirstPoll = fetchIntervalRows(sessionIdA);

    Instant secondDelayedPollAt = BASE_NOW.plusSeconds(330);
    clock.set(secondDelayedPollAt);
    MvcResult finalResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"))
            .andExpect(jsonPath("$.data.session.currentCycle").value(3))
            .andExpect(jsonPath("$.data.session.totalCycles").value(3))
            .andExpect(jsonPath("$.data.session.remainingCycles").value(0))
            .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(0))
            .andReturn();
    drainOutbox();

    // then
    assertThat(roundsAfterFirstPoll).hasSize(2);
    assertThat(intervalsAfterFirstPoll).hasSize(3);
    assertThat(intervalsAfterFirstPoll.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(1L);
    assertIntervalsNonOverlapping(intervalsAfterFirstPoll);

    assertThat(
            objectMapper
                .readTree(finalResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .path("phaseEndsAt")
                .isNull())
        .isTrue();

    List<Map<String, Object>> finalRounds = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> finalIntervals = fetchIntervalRows(sessionIdA);
    assertThat(finalRounds).hasSize(3);
    assertThat(finalIntervals).hasSize(5);
    assertThat(finalIntervals.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(0L);
    assertThat(toEpochMillis(finalIntervals.get(4).get("started_at")))
        .isEqualTo(BASE_NOW.plusSeconds(240).toEpochMilli());
    assertThat(toEpochMillis(finalIntervals.get(4).get("ended_at")))
        .isEqualTo(BASE_NOW.plusSeconds(300).toEpochMilli());
    long round3Id = ((Number) finalRounds.get(2).get("round_id")).longValue();
    assertThat(
            finalIntervals.stream()
                .filter(
                    row ->
                        ((Number) row.get("round_id")).longValue() == round3Id
                            && "BREAK".equals(row.get("kind")))
                .count())
        .isEqualTo(0L);
    assertIntervalsNonOverlapping(finalIntervals);

    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)).get("last_seen_at"))
        .isEqualTo(Long.toString(secondDelayedPollAt.toEpochMilli()));
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-25: 90초 단절 경계(+89.999/+90.000/+90.001초)와 300초 복구 기한은 분리되며 +299.999초 재접속 시 복구·disconnected_at 해제되고 Redis 오류를 단절로 판단하지 않는다")
  void separates90sDisconnectThresholdFrom300sRecoveryDeadlineAndClearsDisconnectMarkerOnRecovery()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountRedisErr = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String redisErrSessionId = startSession(accountRedisErr, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    long tL = BASE_NOW.toEpochMilli();
    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA))
        .isEqualTo((double) (tL + 90_000L));
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA))
        .isEqualTo((double) (tL + 300_000L));
    assertThat(
            redisTemplate
                .opsForZSet()
                .rangeByScore(DISCONNECT_DEADLINES, Double.NEGATIVE_INFINITY, tL + 89_999L))
        .doesNotContain(sessionIdA);
    assertThat(
            redisTemplate
                .opsForZSet()
                .rangeByScore(DISCONNECT_DEADLINES, Double.NEGATIVE_INFINITY, tL + 90_000L))
        .contains(sessionIdA);
    assertThat(
            redisTemplate
                .opsForZSet()
                .rangeByScore(DISCONNECT_DEADLINES, Double.NEGATIVE_INFINITY, tL + 90_001L))
        .contains(sessionIdA);

    redisTemplate
        .opsForHash()
        .put(hashKey(sessionIdA), "disconnected_at", Long.toString(tL + 90_000L));
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)).get("recovery_deadline_at"))
        .isEqualTo(Long.toString(tL + 300_000L));

    // when
    Instant recoverAt = BASE_NOW.plusMillis(299_999L);
    clock.set(recoverAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"));
    drainOutbox();

    doThrow(new RedisConnectionFailureException("simulated redis error"))
        .when(redisClient)
        .syncSession(eq(redisErrSessionId), any(), anyLong(), any());
    Instant redisErrPollAt = BASE_NOW.plusSeconds(100);
    clock.set(redisErrPollAt);
    mockMvc
        .perform(
            get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountRedisErr)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.sessionId").value(redisErrSessionId))
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"));
    runOutboxWorkerOnce();

    // then
    Map<Object, Object> redisAfterRecovery =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(redisAfterRecovery).doesNotContainKey("disconnected_at");
    assertThat(redisAfterRecovery.get("last_seen_at"))
        .isEqualTo(Long.toString(recoverAt.toEpochMilli()));
    assertThat(redisAfterRecovery.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(recoverAt.toEpochMilli() + 300_000L));
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA))
        .isEqualTo((double) (recoverAt.toEpochMilli() + 90_000L));

    assertThat(toEpochMillis(fetchSessionRow(redisErrSessionId).get("last_seen_at")))
        .isEqualTo(redisErrPollAt.toEpochMilli());
    assertThat(fetchSessionRow(redisErrSessionId).get("status")).isEqualTo("FOCUSING");
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-25: 90초 단절 표시나 스케줄러 5초 지연이 있어도 복구 기한은 tL+300초로 고정(390초 미연장)되어 +300.000초부터 만료·null을 반환한다")
  void
      expiresAt300sWithoutExtendingTo390sEvenWhenDisconnectedAtIsMarkedOrSchedulerIsDelayedBy5Seconds()
          throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountApi = createActiveAccount();
    TestAccount accountScheduler = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String apiSessionId = startSession(accountApi, 25, 5, 2, null);
    String schedulerSessionId = startSession(accountScheduler, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    long tL = BASE_NOW.toEpochMilli();
    redisTemplate
        .opsForHash()
        .put(hashKey(apiSessionId), "disconnected_at", Long.toString(tL + 90_000L));
    redisTemplate
        .opsForHash()
        .put(hashKey(schedulerSessionId), "disconnected_at", Long.toString(tL + 90_000L));

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    // when
    clock.set(BASE_NOW.plusMillis(300_000L));
    MvcResult apiExpiredResult =
        mockMvc
            .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountApi)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andReturn();

    clock.set(BASE_NOW.plusSeconds(305));
    boolean expiredByScheduler =
        focusStatusCommandService.expireIfRecoveryDeadlinePassed(
            accountScheduler.userId(), schedulerSessionId);
    MvcResult schedulerAfterResult =
        mockMvc
            .perform(
                get(ACTIVE_SESSION_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(accountScheduler)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andReturn();
    drainOutbox();

    // then
    assertThat(expiredByScheduler).isTrue();
    assertThat(
            objectMapper
                .readTree(apiExpiredResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .isNull())
        .isTrue();
    assertThat(
            objectMapper
                .readTree(schedulerAfterResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .isNull())
        .isTrue();

    for (String expiredId : List.of(apiSessionId, schedulerSessionId)) {
      Map<String, Object> row = fetchSessionRow(expiredId);
      assertThat(row.get("status")).isEqualTo("STOPPED");
      assertThat(toEpochMillis(row.get("updated_at"))).isEqualTo(tL);
      assertThat(redisTemplate.hasKey(hashKey(expiredId))).isFalse();
      assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, expiredId)).isNull();
      assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, expiredId)).isNull();
    }

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-26: +299.999초에 진입한 active GET이 잠금을 +300.001초에 획득하면 잠금 내부 시각으로 재검증해 만료 정산(200 null)한다")
  void expiresWhenActiveRequestEntersBeforeDeadlineButAcquiresLockAfterDeadline() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant preLockTime = BASE_NOW.plusMillis(299_999L);
    Instant inLockExpiredTime = BASE_NOW.plusMillis(300_001L);
    clock.set(preLockTime);

    CountDownLatch lockAcquired = new CountDownLatch(1);
    CountDownLatch releaseLock = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);

    // when
    MvcResult activeResult;
    try {
      Future<?> lockHolder =
          executor.submit(
              () ->
                  transactionTemplate.executeWithoutResult(
                      status -> {
                        jdbcTemplate.queryForObject(
                            "SELECT users_id FROM users WHERE users_id = ? FOR UPDATE",
                            String.class,
                            accountA.userId());
                        lockAcquired.countDown();
                        try {
                          assertThat(releaseLock.await(10, TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException interrupted) {
                          Thread.currentThread().interrupt();
                          throw new IllegalStateException(interrupted);
                        }
                      }));
      assertThat(lockAcquired.await(10, TimeUnit.SECONDS)).isTrue();

      Future<MvcResult> activeFuture =
          executor.submit(
              () ->
                  mockMvc
                      .perform(
                          get(ACTIVE_SESSION_PATH)
                              .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
                      .andReturn());

      Thread.sleep(200L);
      clock.set(inLockExpiredTime);
      releaseLock.countDown();

      lockHolder.get(10, TimeUnit.SECONDS);
      activeResult = activeFuture.get(10, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }
    drainOutbox();

    // then
    assertThat(activeResult.getResponse().getStatus()).isEqualTo(200);
    assertThat(
            objectMapper
                .readTree(activeResult.getResponse().getContentAsString())
                .path("data")
                .path("session")
                .isNull())
        .isTrue();
    Map<String, Object> sessionAfterA = fetchSessionRow(sessionIdA);
    assertThat(sessionAfterA.get("status")).isEqualTo("STOPPED");
    assertThat(toEpochMillis(sessionAfterA.get("updated_at"))).isEqualTo(BASE_NOW.toEpochMilli());
    assertThat(countDeleteOutboxRows(sessionIdA)).isEqualTo(1);
    assertThat(redisTemplate.hasKey(hashKey(sessionIdA))).isFalse();
    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-26: 만료 후보 조회 이후 정상 접속으로 last_seen이 갱신되면 스케줄러는 잠금 내부 재검증으로 종료를 건너뛰고 다중 노드 동시 정산에서도 중복 정산·삭제를 방지한다")
  void skipsStaleSchedulerCandidateAfterReconnectAndDeduplicatesMultiNodeConcurrentSettlement()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountReconnected = createActiveAccount();
    TestAccount accountMultiNode = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String reconnectedId = startSession(accountReconnected, 25, 5, 2, null);
    String multiNodeId = startSession(accountMultiNode, 25, 5, 2, null);
    String controlSessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> controlBeforeB = fetchSessionRow(controlSessionIdB);
    Map<Object, Object> controlRedisBeforeB =
        redisTemplate.opsForHash().entries(hashKey(controlSessionIdB));

    Instant reconnectAt = BASE_NOW.plusSeconds(299);
    clock.set(reconnectAt);
    mockMvc
        .perform(
            get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountReconnected)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.sessionId").value(reconnectedId));
    drainOutbox();

    Map<String, Object> reconnectedBeforeScheduler = fetchSessionRow(reconnectedId);
    Map<Object, Object> reconnectedRedisBeforeScheduler =
        redisTemplate.opsForHash().entries(hashKey(reconnectedId));

    // when
    clock.set(BASE_NOW.plusMillis(300_001L));
    boolean staleCandidateExpired =
        focusStatusCommandService.expireIfRecoveryDeadlinePassed(
            accountReconnected.userId(), reconnectedId);

    CountDownLatch startLatch = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    List<Boolean> multiNodeResults;
    try {
      Callable<Boolean> nodeTask =
          () -> {
            assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
            return focusStatusCommandService.expireIfRecoveryDeadlinePassed(
                accountMultiNode.userId(), multiNodeId);
          };
      Future<Boolean> node1 = executor.submit(nodeTask);
      Future<Boolean> node2 = executor.submit(nodeTask);
      startLatch.countDown();
      multiNodeResults = List.of(node1.get(15, TimeUnit.SECONDS), node2.get(15, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
    }
    drainOutbox();

    // then
    assertThat(staleCandidateExpired).isFalse();
    assertThat(fetchSessionRow(reconnectedId)).isEqualTo(reconnectedBeforeScheduler);
    assertThat(countDeleteOutboxRows(reconnectedId)).isEqualTo(0);
    assertThat(redisTemplate.opsForHash().entries(hashKey(reconnectedId)))
        .isEqualTo(reconnectedRedisBeforeScheduler);

    assertThat(multiNodeResults.stream().filter(Boolean::booleanValue).count()).isEqualTo(1L);
    assertThat(multiNodeResults.stream().filter(result -> !result).count()).isEqualTo(1L);
    Map<String, Object> multiNodeRow = fetchSessionRow(multiNodeId);
    assertThat(multiNodeRow.get("status")).isEqualTo("STOPPED");
    assertThat(toEpochMillis(multiNodeRow.get("updated_at"))).isEqualTo(BASE_NOW.toEpochMilli());
    assertThat(countDeleteOutboxRows(multiNodeId)).isEqualTo(1);
    assertThat(redisTemplate.hasKey(hashKey(multiNodeId))).isFalse();

    assertThat(fetchSessionRow(controlSessionIdB)).isEqualTo(controlBeforeB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(controlSessionIdB)))
        .isEqualTo(controlRedisBeforeB);
  }

  private int countDeleteOutboxRows(String sessionId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_session_outbox "
                + "WHERE session_id = ? AND event_type = 'DELETE_SESSION'",
            Integer.class,
            sessionId);
    return count == null ? 0 : count;
  }

  private List<StartOutcome> runConcurrentStatusActions(
      TestAccount account, String sessionId, String action1, String action2) throws Exception {
    CountDownLatch startLatch = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<StartOutcome> future1 =
          executor.submit(concurrentStatusTask(startLatch, account, sessionId, action1));
      Future<StartOutcome> future2 =
          executor.submit(concurrentStatusTask(startLatch, account, sessionId, action2));
      startLatch.countDown();
      return List.of(future1.get(15, TimeUnit.SECONDS), future2.get(15, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName(
      "BE-EDGE-27: Redis Hash·ZSET·전체 키 유실과 오래된 AOF에서도 MySQL 원본 기한·버전으로 재구축하며 기한을 임의 연장하지 않는다")
  void rebuildsRedisFromMysqlTruthAfterKeyLossOrStaleAofWithoutExtendingDeadline()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionA = fetchSessionRow(sessionIdA);
    long originalLastSeenMillisA = toEpochMillis(beforeSessionA.get("last_seen_at"));
    long originalEventVersionA = ((Number) beforeSessionA.get("event_version")).longValue();
    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    // when
    redisTemplate.delete(hashKey(sessionIdA));
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    clock.set(BASE_NOW.plusSeconds(40));
    boolean rebuiltAfterHashLoss =
        redisClient.syncSession(
            sessionIdA,
            accountA.userId(),
            originalLastSeenMillisA,
            Long.toString(originalEventVersionA));

    // then
    assertThat(rebuiltAfterHashLoss).isTrue();
    Map<Object, Object> rebuiltHashAfterHashLoss =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(rebuiltHashAfterHashLoss.get("last_seen_at"))
        .isEqualTo(Long.toString(originalLastSeenMillisA));
    assertThat(rebuiltHashAfterHashLoss.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(originalLastSeenMillisA + 300_000L));
    assertThat(rebuiltHashAfterHashLoss.get("event_version"))
        .isEqualTo(Long.toString(originalEventVersionA));

    // when
    redisTemplate.opsForZSet().remove(RECOVERY_DEADLINES, sessionIdA);
    redisTemplate.opsForZSet().remove(DISCONNECT_DEADLINES, sessionIdA);
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    boolean rebuiltAfterZsetLoss =
        redisClient.syncSession(
            sessionIdA,
            accountA.userId(),
            originalLastSeenMillisA,
            Long.toString(originalEventVersionA));

    // then
    assertThat(rebuiltAfterZsetLoss).isTrue();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA))
        .isEqualTo((double) (originalLastSeenMillisA + 300_000L));
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA))
        .isEqualTo((double) (originalLastSeenMillisA + 90_000L));
    assertThat(toEpochMillis(fetchSessionRow(sessionIdA).get("last_seen_at")))
        .isEqualTo(originalLastSeenMillisA);

    // when
    redisTemplate.delete(List.of(hashKey(sessionIdA), versionKey(sessionIdA)));
    redisTemplate.opsForZSet().remove(RECOVERY_DEADLINES, sessionIdA);
    redisTemplate.opsForZSet().remove(DISCONNECT_DEADLINES, sessionIdA);
    clock.set(BASE_NOW.plusSeconds(60));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"));
    drainOutbox();

    // then
    Map<String, Object> afterFullLossSessionA = fetchSessionRow(sessionIdA);
    long updatedLastSeenMillisA = toEpochMillis(afterFullLossSessionA.get("last_seen_at"));
    long updatedEventVersionA = ((Number) afterFullLossSessionA.get("event_version")).longValue();
    assertThat(updatedLastSeenMillisA).isEqualTo(BASE_NOW.plusSeconds(60).toEpochMilli());
    Map<Object, Object> rebuiltHashAfterFullLoss =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(rebuiltHashAfterFullLoss.get("last_seen_at"))
        .isEqualTo(Long.toString(updatedLastSeenMillisA));
    assertThat(rebuiltHashAfterFullLoss.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(updatedLastSeenMillisA + 300_000L));
    assertThat(rebuiltHashAfterFullLoss.get("event_version"))
        .isEqualTo(Long.toString(updatedEventVersionA));

    // when
    redisTemplate.opsForValue().set(versionKey(sessionIdA), "1");
    redisTemplate
        .opsForHash()
        .put(hashKey(sessionIdA), "last_seen_at", Long.toString(originalLastSeenMillisA));
    redisTemplate
        .opsForHash()
        .put(
            hashKey(sessionIdA),
            "recovery_deadline_at",
            Long.toString(originalLastSeenMillisA + 300_000L));
    redisTemplate.opsForHash().put(hashKey(sessionIdA), "event_version", "1");
    redisTemplate
        .opsForZSet()
        .add(RECOVERY_DEADLINES, sessionIdA, originalLastSeenMillisA + 300_000L);
    boolean rebuiltOverStaleAof =
        redisClient.syncSession(
            sessionIdA,
            accountA.userId(),
            updatedLastSeenMillisA,
            Long.toString(updatedEventVersionA));

    // then
    assertThat(rebuiltOverStaleAof).isTrue();
    Map<Object, Object> afterStaleAofHash = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(afterStaleAofHash.get("last_seen_at"))
        .isEqualTo(Long.toString(updatedLastSeenMillisA));
    assertThat(afterStaleAofHash.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(updatedLastSeenMillisA + 300_000L));
    assertThat(afterStaleAofHash.get("event_version"))
        .isEqualTo(Long.toString(updatedEventVersionA));
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-27: Redis 전체 장애에서도 MySQL 커밋 API는 200 정상 처리되고 서버 재시작 후 만료된 lease Outbox와 활성 상태가 복구된다")
  void keepsMysqlCommittedApiWorkingDuringRedisOutageAndRecoversAfterServerRestart()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    doThrow(new RedisConnectionFailureException("Redis total outage"))
        .when(redisClient)
        .syncSession(eq(sessionIdA), any(), anyLong(), any());

    // when
    clock.set(BASE_NOW.plusSeconds(60));
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.phaseRemainingSeconds").value(1440));
    runOutboxWorkerOnce();

    // then
    Map<String, Object> pausedSessionA = fetchSessionRow(sessionIdA);
    long pausedVersionA = ((Number) pausedSessionA.get("event_version")).longValue();
    long pausedLastSeenMillisA = toEpochMillis(pausedSessionA.get("last_seen_at"));
    assertThat(pausedSessionA.get("status")).isEqualTo("PAUSED");
    Map<String, Object> failedOutbox = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(failedOutbox.get("status")).isEqualTo("PENDING");
    assertThat(((Number) failedOutbox.get("retry_count")).intValue()).isEqualTo(1);

    // when
    reset(redisClient);
    Instant restartAt = BASE_NOW.plusSeconds(120);
    clock.set(restartAt);
    jdbcTemplate.update(
        "UPDATE focus_session_outbox SET status = 'PROCESSING', claim_token = 'crashed-node', "
            + "lease_until = ?, next_retry_at = ? WHERE session_id = ? AND event_version = ?",
        Timestamp.valueOf(LocalDateTime.ofInstant(restartAt.minusSeconds(1), ZoneOffset.UTC)),
        Timestamp.valueOf(LocalDateTime.ofInstant(restartAt.minusSeconds(10), ZoneOffset.UTC)),
        sessionIdA,
        pausedVersionA);
    runOutboxWorkerOnce();

    // then
    Map<String, Object> deliveredOutbox = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(deliveredOutbox.get("status")).isEqualTo("COMPLETED");
    Map<Object, Object> recoveredHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(recoveredHashA.get("last_seen_at")).isEqualTo(Long.toString(pausedLastSeenMillisA));
    assertThat(recoveredHashA.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(pausedLastSeenMillisA + 300_000L));
    assertThat(recoveredHashA.get("event_version")).isEqualTo(Long.toString(pausedVersionA));

    // when
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1440))
        .andExpect(jsonPath("$.data.session.phaseEndsAt").doesNotExist());
    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-27: MySQL 접근 불가 시 500을 반환하고 정산을 보류하며 종료 기록 집계는 확정 구간만 사용하고 열린 구간을 추정 연장하지 않는다")
  void returns500AndDefersSettlementOnMysqlOutageAndExcludesOpenIntervalsFromFinalRecords()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionA = fetchSessionRow(sessionIdA);
    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    int beforeOutboxCountA = countOutboxRows(sessionIdA);

    clock.set(BASE_NOW.plusSeconds(310));
    doThrow(new DataAccessResourceFailureException("MySQL unavailable"))
        .when(focusSessionRepository)
        .findAllByUserIdAndStatusInForUpdate(eq(accountA.userId()), any());

    // when
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INTERNAL_SERVER_ERROR"));

    // then
    reset(focusSessionRepository);
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(beforeSessionA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(beforeOutboxCountA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEqualTo(beforeRedisHashA);
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);

    // when
    LocalDateTime startedUtc = LocalDateTime.ofInstant(BASE_NOW, ZoneOffset.UTC);
    String damagedEndedSessionId =
        saveEndedSessionFixture(
            accountA.userId(),
            null,
            FocusSessionStatus.STOPPED,
            startedUtc,
            startedUtc.plusSeconds(180),
            120L);
    List<Map<String, Object>> damagedRounds = fetchRoundRows(damagedEndedSessionId);
    long roundId = ((Number) damagedRounds.get(0).get("round_id")).longValue();
    focusIntervalRepository.saveAndFlush(
        new FocusInterval(roundId, FocusIntervalKind.FOCUS, startedUtc.plusSeconds(120)));

    // then
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, damagedEndedSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(2))
        .andExpect(jsonPath("$.data.totalPausedMinutes").value(0))
        .andExpect(jsonPath("$.data.totalBreakMinutes").value(0));

    mockMvc
        .perform(
            get(STATISTICS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("period", "DAY")
                .param("date", "2026-10-13"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.summary.focusSeconds").value(120));
  }

  @Test
  @DisplayName(
      "BE-EDGE-28: Outbox 선점은 최대 50건·30초 lease 조건부 UPDATE로 동작하며 두 작업자 동시 선점 시 중복 없이 1건만 선점한다")
  void claimsBatchUpTo50WithConditionalUpdateAndPreventsDuplicateConcurrentClaim()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    LocalDateTime baseUtc = LocalDateTime.ofInstant(BASE_NOW, ZoneOffset.UTC);
    String payloadA =
        objectMapper.writeValueAsString(
            Map.of(
                "usersId",
                accountA.userId(),
                "lastSeenAtEpochMillis",
                BASE_NOW.toEpochMilli(),
                "eventVersion",
                "1"));
    for (int index = 0; index < 55; index++) {
      jdbcTemplate.update(
          "INSERT INTO focus_session_outbox "
              + "(session_id, event_type, event_version, payload, status, retry_count, "
              + "next_retry_at, created_at, updated_at) "
              + "VALUES (?, 'SYNC_SESSION', ?, ?, 'PENDING', 0, ?, ?, ?)",
          sessionIdA,
          1000L + index,
          payloadA,
          Timestamp.valueOf(baseUtc),
          Timestamp.valueOf(baseUtc),
          Timestamp.valueOf(baseUtc));
    }

    // when
    List<FocusSessionOutboxClaim> firstBatch = claimService.claimBatch();
    List<FocusSessionOutboxClaim> secondBatch = claimService.claimBatch();

    // then
    assertThat(firstBatch).hasSize(50);
    assertThat(secondBatch).hasSize(5);
    Map<String, Object> sampleClaimedRow =
        jdbcTemplate.queryForMap(
            "SELECT status, claim_token, lease_until FROM focus_session_outbox WHERE outbox_id = ?",
            firstBatch.get(0).outboxId());
    assertThat(sampleClaimedRow.get("status")).isEqualTo("PROCESSING");
    assertThat(sampleClaimedRow.get("claim_token")).isEqualTo(firstBatch.get(0).claimToken());
    assertThat(toEpochMillis(sampleClaimedRow.get("lease_until")))
        .isEqualTo(BASE_NOW.plusSeconds(30).toEpochMilli());

    jdbcTemplate.update(
        "DELETE FROM focus_session_outbox WHERE session_id = ? AND event_version >= 1000",
        sessionIdA);

    // when
    clock.set(BASE_NOW.plusSeconds(60));
    updateSessionStatus(accountA, sessionIdA, "PAUSE");
    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch startLatch = new CountDownLatch(1);
    try {
      Callable<List<FocusSessionOutboxClaim>> workerTask =
          () -> {
            assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
            return claimService.claimBatch();
          };
      Future<List<FocusSessionOutboxClaim>> future1 = executor.submit(workerTask);
      Future<List<FocusSessionOutboxClaim>> future2 = executor.submit(workerTask);
      startLatch.countDown();
      List<FocusSessionOutboxClaim> claims1 = future1.get(15, TimeUnit.SECONDS);
      List<FocusSessionOutboxClaim> claims2 = future2.get(15, TimeUnit.SECONDS);

      // then
      List<FocusSessionOutboxClaim> combined = new ArrayList<>();
      combined.addAll(claims1);
      combined.addAll(claims2);
      assertThat(combined).hasSize(1);
      assertThat(Math.min(claims1.size(), claims2.size())).isZero();

      deliveryService.deliver(combined.get(0));
      Map<String, Object> pausedSessionA = fetchSessionRow(sessionIdA);
      long pausedVersionA = ((Number) pausedSessionA.get("event_version")).longValue();
      long pausedLastSeenMillisA = toEpochMillis(pausedSessionA.get("last_seen_at"));
      assertThat(fetchOutboxDetailRow(sessionIdA, pausedVersionA).get("status"))
          .isEqualTo("COMPLETED");
      Map<Object, Object> redisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
      assertThat(redisHashA.get("last_seen_at")).isEqualTo(Long.toString(pausedLastSeenMillisA));
      assertThat(redisHashA.get("event_version")).isEqualTo(Long.toString(pausedVersionA));
      assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
      assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB)))
          .isEqualTo(beforeRedisHashB);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName(
      "BE-EDGE-28: PROCESSING 프로세스 종료 후 30초 lease 만료 시 새 claim_token으로 재선점하고 이전 토큰의 완료·실패 기록은 무시한다")
  void reclaimsAfter30SecondLeaseAndIgnoresStaleClaimTokenCompletionAndFailure() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Instant pauseAt = BASE_NOW.plusSeconds(60);
    clock.set(pauseAt);
    updateSessionStatus(accountA, sessionIdA, "PAUSE");

    Map<String, Object> pausedSessionA = fetchSessionRow(sessionIdA);
    long pausedVersionA = ((Number) pausedSessionA.get("event_version")).longValue();
    long pausedLastSeenMillisA = toEpochMillis(pausedSessionA.get("last_seen_at"));
    List<Map<String, Object>> intervalsAfterPause = fetchIntervalRows(sessionIdA);

    // when
    List<FocusSessionOutboxClaim> crashedWorkerClaims = claimService.claimBatch();
    assertThat(crashedWorkerClaims).hasSize(1);
    FocusSessionOutboxClaim staleClaim = crashedWorkerClaims.get(0);

    clock.set(pauseAt.plusMillis(29_999L));
    List<FocusSessionOutboxClaim> beforeLeaseExpiryClaims = claimService.claimBatch();

    // then
    assertThat(beforeLeaseExpiryClaims).isEmpty();
    Map<String, Object> stillLockedRow = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(stillLockedRow.get("status")).isEqualTo("PROCESSING");
    assertThat(stillLockedRow.get("claim_token")).isEqualTo(staleClaim.claimToken());
    assertThat(toEpochMillis(stillLockedRow.get("lease_until")))
        .isEqualTo(pauseAt.plusSeconds(30).toEpochMilli());

    // when
    Instant reclaimAt = pauseAt.plusSeconds(30);
    clock.set(reclaimAt);
    List<FocusSessionOutboxClaim> reclaimedClaims = claimService.claimBatch();

    // then
    assertThat(reclaimedClaims).hasSize(1);
    FocusSessionOutboxClaim freshClaim = reclaimedClaims.get(0);
    assertThat(freshClaim.outboxId()).isEqualTo(staleClaim.outboxId());
    assertThat(freshClaim.claimToken()).isNotEqualTo(staleClaim.claimToken());
    Map<String, Object> reclaimedRow = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(reclaimedRow.get("status")).isEqualTo("PROCESSING");
    assertThat(reclaimedRow.get("claim_token")).isEqualTo(freshClaim.claimToken());
    assertThat(toEpochMillis(reclaimedRow.get("lease_until")))
        .isEqualTo(reclaimAt.plusSeconds(30).toEpochMilli());

    // when
    deliveryService.deliver(staleClaim);
    retryService.recordFailure(staleClaim, "StaleWorkerTimeout");

    // then
    Map<String, Object> afterStaleAttempts = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(afterStaleAttempts.get("status")).isEqualTo("PROCESSING");
    assertThat(afterStaleAttempts.get("claim_token")).isEqualTo(freshClaim.claimToken());
    assertThat(((Number) afterStaleAttempts.get("retry_count")).intValue()).isZero();
    assertThat(afterStaleAttempts.get("last_error")).isNull();
    assertThat(afterStaleAttempts.get("processed_at")).isNull();

    // when
    deliveryService.deliver(freshClaim);

    // then
    Map<String, Object> completedRow = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(completedRow.get("status")).isEqualTo("COMPLETED");
    assertThat(completedRow.get("claim_token")).isNull();
    assertThat(completedRow.get("processed_at")).isNotNull();
    Map<Object, Object> redisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(redisHashA.get("last_seen_at")).isEqualTo(Long.toString(pausedLastSeenMillisA));
    assertThat(redisHashA.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(pausedLastSeenMillisA + 300_000L));
    assertThat(redisHashA.get("event_version")).isEqualTo(Long.toString(pausedVersionA));
    assertThat(fetchIntervalRows(sessionIdA)).isEqualTo(intervalsAfterPause);
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName("BE-EDGE-29: Redis 반영 성공 후 Outbox 완료 기록 실패·타임아웃 재실행은 멱등하게 수렴하며 종료 세션을 부활시키지 않는다")
  void replaysIdempotentlyAfterRedisSuccessAndOutboxCompletionFailureWithoutResurrectingEnded()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    clock.set(BASE_NOW.plusSeconds(60));
    updateSessionStatus(accountA, sessionIdA, "PAUSE");
    Map<String, Object> pausedSessionA = fetchSessionRow(sessionIdA);
    long pausedVersionA = ((Number) pausedSessionA.get("event_version")).longValue();
    long pausedLastSeenMillisA = toEpochMillis(pausedSessionA.get("last_seen_at"));

    doThrow(new DataAccessResourceFailureException("Outbox completion failure after Redis sync"))
        .when(outboxRepository)
        .markCompleted(any(), any(), any());

    // when
    runOutboxWorkerOnce();

    // then
    Map<Object, Object> hashAfterFirstAttempt =
        redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(hashAfterFirstAttempt.get("last_seen_at"))
        .isEqualTo(Long.toString(pausedLastSeenMillisA));
    assertThat(hashAfterFirstAttempt.get("event_version")).isEqualTo(Long.toString(pausedVersionA));
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA))
        .isEqualTo((double) (pausedLastSeenMillisA + 300_000L));
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA))
        .isEqualTo((double) (pausedLastSeenMillisA + 90_000L));
    Map<String, Object> failedSyncOutbox = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(failedSyncOutbox.get("status")).isEqualTo("PENDING");
    assertThat(((Number) failedSyncOutbox.get("retry_count")).intValue()).isEqualTo(1);

    // when
    reset(outboxRepository);
    clock.set(BASE_NOW.plusSeconds(65));
    runOutboxWorkerOnce();

    // then
    assertThat(fetchOutboxDetailRow(sessionIdA, pausedVersionA).get("status"))
        .isEqualTo("COMPLETED");
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)))
        .isEqualTo(hashAfterFirstAttempt);

    // when
    clock.set(BASE_NOW.plusSeconds(120));
    updateSessionStatus(accountA, sessionIdA, "STOP");
    Map<String, Object> stoppedSessionA = fetchSessionRow(sessionIdA);
    long stoppedVersionA = ((Number) stoppedSessionA.get("event_version")).longValue();

    doThrow(new DataAccessResourceFailureException("Network timeout after Redis delete"))
        .when(outboxRepository)
        .markCompleted(any(), any(), any());
    runOutboxWorkerOnce();

    // then
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForValue().get(versionKey(sessionIdA)))
        .isEqualTo(Long.toString(stoppedVersionA));
    assertThat(fetchOutboxDetailRow(sessionIdA, stoppedVersionA).get("status"))
        .isEqualTo("PENDING");

    // when
    reset(outboxRepository);
    clock.set(BASE_NOW.plusSeconds(125));
    runOutboxWorkerOnce();
    boolean staleResurrectApplied =
        redisClient.syncSession(
            sessionIdA, accountA.userId(), pausedLastSeenMillisA, Long.toString(pausedVersionA));

    // then
    assertThat(fetchOutboxDetailRow(sessionIdA, stoppedVersionA).get("status"))
        .isEqualTo("COMPLETED");
    assertThat(staleResurrectApplied).isFalse();
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-29: Lua 스크립트는 Hash·두 ZSET·버전 키를 원자적으로 갱신·삭제하고 BIGINT 정밀도와 세션 키의 Cluster 동일 슬롯을 보존한다")
  void preservesLuaAtomicityBigintPrecisionAndSessionKeyClusterSlot() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    long t1 = BASE_NOW.plusSeconds(10).toEpochMilli();
    long t2 = BASE_NOW.plusSeconds(20).toEpochMilli();
    String bigintLow = "9007199254740992";
    String bigintHigh = "9007199254740993";
    String bigintMax = Long.toString(Long.MAX_VALUE);

    // when
    boolean syncedHigh = redisClient.syncSession(sessionIdA, accountA.userId(), t2, bigintHigh);
    boolean rejectedLow = redisClient.syncSession(sessionIdA, accountA.userId(), t1, bigintLow);
    boolean idempotentHigh = redisClient.syncSession(sessionIdA, accountA.userId(), t2, bigintHigh);

    // then
    assertThat(syncedHigh).isTrue();
    assertThat(rejectedLow).isFalse();
    assertThat(idempotentHigh).isTrue();
    Map<Object, Object> hashAfterHigh = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(hashAfterHigh.get("last_seen_at")).isEqualTo(Long.toString(t2));
    assertThat(hashAfterHigh.get("recovery_deadline_at")).isEqualTo(Long.toString(t2 + 300_000L));
    assertThat(hashAfterHigh.get("event_version")).isEqualTo(bigintHigh);
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA))
        .isEqualTo((double) (t2 + 300_000L));
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA))
        .isEqualTo((double) (t2 + 90_000L));
    assertThat(redisTemplate.opsForValue().get(versionKey(sessionIdA))).isEqualTo(bigintHigh);

    // when
    boolean deletedMax = redisClient.deleteSession(sessionIdA, bigintMax);
    boolean rejectedAfterDelete =
        redisClient.syncSession(sessionIdA, accountA.userId(), t2, bigintHigh);
    int hashKeySlot = computeRedisClusterSlot(hashKey(sessionIdA));
    int versionKeySlot = computeRedisClusterSlot(versionKey(sessionIdA));

    // then
    assertThat(deletedMax).isTrue();
    assertThat(rejectedAfterDelete).isFalse();
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    assertThat(redisTemplate.opsForZSet().score(RECOVERY_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForZSet().score(DISCONNECT_DEADLINES, sessionIdA)).isNull();
    assertThat(redisTemplate.opsForValue().get(versionKey(sessionIdA))).isEqualTo(bigintMax);
    assertThat(hashKeySlot).isEqualTo(versionKeySlot);
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-30: Redis 지속 장애 시 5·10·20·40·80초 지수 재시도 후 6회차 실패에서 retry_count=6 FAILED로 보존된다")
  void exhaustsExponentialBackoffRetriesAndPreservesFailedOutboxRow() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    Scheduled scheduledAnnotation =
        FocusSessionOutboxScheduler.class.getMethod("processOutbox").getAnnotation(Scheduled.class);
    assertThat(scheduledAnnotation).isNotNull();
    assertThat(scheduledAnnotation.fixedDelay()).isEqualTo(5000L);

    Instant cursor = BASE_NOW.plusSeconds(60);
    clock.set(cursor);
    updateSessionStatus(accountA, sessionIdA, "PAUSE");
    long pausedVersionA = ((Number) fetchSessionRow(sessionIdA).get("event_version")).longValue();
    Map<String, Object> initialOutbox = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(((Number) initialOutbox.get("retry_count")).intValue()).isZero();
    assertThat(initialOutbox.get("status")).isEqualTo("PENDING");

    doThrow(new RedisConnectionFailureException("Redis persistent outage"))
        .when(redisClient)
        .syncSession(eq(sessionIdA), any(), anyLong(), any());

    long[] expectedDelays = {5L, 10L, 20L, 40L, 80L};

    // when
    for (int attempt = 1; attempt <= expectedDelays.length; attempt++) {
      clock.set(cursor);
      runOutboxWorkerOnce();

      Map<String, Object> row = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
      long expectedNextRetryMillis = cursor.plusSeconds(expectedDelays[attempt - 1]).toEpochMilli();
      assertThat(row.get("status")).isEqualTo("PENDING");
      assertThat(((Number) row.get("retry_count")).intValue()).isEqualTo(attempt);
      assertThat(toEpochMillis(row.get("next_retry_at"))).isEqualTo(expectedNextRetryMillis);
      assertThat(row.get("last_error")).isEqualTo("RedisConnectionFailureException");

      clock.set(Instant.ofEpochMilli(expectedNextRetryMillis - 1L));
      assertThat(claimService.claimBatch()).isEmpty();
      cursor = Instant.ofEpochMilli(expectedNextRetryMillis);
    }

    clock.set(cursor);
    runOutboxWorkerOnce();

    // then
    Map<String, Object> failedRow = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(failedRow.get("status")).isEqualTo("FAILED");
    assertThat(((Number) failedRow.get("retry_count")).intValue()).isEqualTo(6);
    assertThat(failedRow.get("claim_token")).isNull();
    assertThat(failedRow.get("lease_until")).isNull();
    assertThat(failedRow.get("last_error")).isEqualTo("RedisConnectionFailureException");

    reset(redisClient);
    clock.set(cursor.plusSeconds(1000));
    assertThat(claimService.claimBatch()).isEmpty();
    assertThat(fetchOutboxDetailRow(sessionIdA, pausedVersionA).get("status")).isEqualTo("FAILED");
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName("BE-EDGE-30: Redis 복구 후 FAILED 수동 재처리 시 Redis가 원본과 수렴하고 완료 Outbox는 작업자가 임의 삭제하지 않는다")
  void convergesRedisAfterRecoveryViaManualRequeueOrNextPollAndPreservesCompletedRetention()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Instant pauseAt = BASE_NOW.plusSeconds(60);
    clock.set(pauseAt);
    updateSessionStatus(accountA, sessionIdA, "PAUSE");
    Map<String, Object> pausedSessionA = fetchSessionRow(sessionIdA);
    long pausedVersionA = ((Number) pausedSessionA.get("event_version")).longValue();
    long pausedLastSeenMillisA = toEpochMillis(pausedSessionA.get("last_seen_at"));

    jdbcTemplate.update(
        "UPDATE focus_session_outbox SET status = 'FAILED', retry_count = 6, "
            + "last_error = 'RedisConnectionFailureException' "
            + "WHERE session_id = ? AND event_version = ?",
        sessionIdA,
        pausedVersionA);

    // when
    Instant recoveryAt = pauseAt.plusSeconds(200);
    clock.set(recoveryAt);
    jdbcTemplate.update(
        "UPDATE focus_session_outbox SET status = 'PENDING', next_retry_at = ?, "
            + "claim_token = NULL, lease_until = NULL "
            + "WHERE session_id = ? AND event_version = ?",
        Timestamp.valueOf(LocalDateTime.ofInstant(recoveryAt, ZoneOffset.UTC)),
        sessionIdA,
        pausedVersionA);
    runOutboxWorkerOnce();

    // then
    Map<String, Object> completedRow = fetchOutboxDetailRow(sessionIdA, pausedVersionA);
    assertThat(completedRow.get("status")).isEqualTo("COMPLETED");
    assertThat(completedRow.get("processed_at")).isNotNull();
    Map<Object, Object> redisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(redisHashA.get("last_seen_at")).isEqualTo(Long.toString(pausedLastSeenMillisA));
    assertThat(redisHashA.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(pausedLastSeenMillisA + 300_000L));
    assertThat(redisHashA.get("event_version")).isEqualTo(Long.toString(pausedVersionA));

    // when
    clock.set(recoveryAt.plus(Duration.ofDays(8)));
    runOutboxWorkerOnce();

    // then
    assertThat(fetchOutboxDetailRow(sessionIdA, pausedVersionA).get("status"))
        .isEqualTo("COMPLETED");
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-31: 정상 폴링만 last_seen·version·Outbox를 원자 저장하고 updated_at을 유지하며 실패·타 기능 요청은 갱신하지 않는다")
  void updatesContactAtomicallyOnlyOnValidActivePollsWithoutChangingUpdatedAt() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String secondDeviceTokenA = issueAdditionalDeviceToken(accountA.userId());
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> initialSessionA = fetchSessionRow(sessionIdA);
    long initialUpdatedAtA = toEpochMillis(initialSessionA.get("updated_at"));
    long initialVersionA = ((Number) initialSessionA.get("event_version")).longValue();
    int initialOutboxCountA = countOutboxRows(sessionIdA);
    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    // when
    Instant firstPollAt = BASE_NOW.plusSeconds(30);
    clock.set(firstPollAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA));

    Instant secondPollAt = BASE_NOW.plusSeconds(60);
    clock.set(secondPollAt);
    mockMvc
        .perform(
            get(ACTIVE_SESSION_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + secondDeviceTokenA))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA));

    Map<String, Object> afterPollsSessionA = fetchSessionRow(sessionIdA);
    long versionAfterPolls = ((Number) afterPollsSessionA.get("event_version")).longValue();
    int outboxCountAfterPolls = countOutboxRows(sessionIdA);

    clock.set(BASE_NOW.plusSeconds(90));
    mockMvc.perform(get(ACTIVE_SESSION_PATH)).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "RESUME"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));
    mockMvc
        .perform(get("/api/v1/todos").header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get(SESSION_LIST_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("period", "WEEK")
                .param("date", "2026-10-13"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get(STATISTICS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("period", "DAY")
                .param("date", "2026-10-13"))
        .andExpect(status().isOk());

    drainOutbox();

    // then
    Map<String, Object> finalSessionA = fetchSessionRow(sessionIdA);
    assertThat(versionAfterPolls).isEqualTo(initialVersionA + 2L);
    assertThat(outboxCountAfterPolls).isEqualTo(initialOutboxCountA + 2);
    assertThat(((Number) finalSessionA.get("event_version")).longValue())
        .isEqualTo(versionAfterPolls);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountAfterPolls);
    assertThat(toEpochMillis(finalSessionA.get("last_seen_at")))
        .isEqualTo(secondPollAt.toEpochMilli());
    assertThat(toEpochMillis(finalSessionA.get("updated_at"))).isEqualTo(initialUpdatedAtA);
    Map<Object, Object> finalRedisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(finalRedisHashA.get("last_seen_at"))
        .isEqualTo(Long.toString(secondPollAt.toEpochMilli()));
    assertThat(finalRedisHashA.get("event_version")).isEqualTo(Long.toString(versionAfterPolls));
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName("BE-EDGE-31: 다중 탭·기기 반복 폴링과 지연 작업자 적체에서도 최신 접속·버전이 보존되고 일괄 전달 후 Redis가 수렴한다")
  void handlesConcurrentMultiTabPollingAndDelayedOutboxBacklogWithoutLosingLatestContact()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String secondDeviceTokenA = issueAdditionalDeviceToken(accountA.userId());
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> initialSessionA = fetchSessionRow(sessionIdA);
    long initialUpdatedAtA = toEpochMillis(initialSessionA.get("updated_at"));
    long initialVersionA = ((Number) initialSessionA.get("event_version")).longValue();
    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);

    int rounds = 10;
    int expectedTotalPolls = rounds * 2;
    ExecutorService executor = Executors.newFixedThreadPool(2);
    Instant lastPollAt = BASE_NOW;

    // when
    try {
      for (int step = 1; step <= rounds; step++) {
        lastPollAt = BASE_NOW.plusSeconds(step * 30L);
        clock.set(lastPollAt);
        CountDownLatch startLatch = new CountDownLatch(1);
        Callable<Integer> device1Task =
            () -> {
              assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
              return mockMvc
                  .perform(
                      get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
                  .andReturn()
                  .getResponse()
                  .getStatus();
            };
        Callable<Integer> device2Task =
            () -> {
              assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
              return mockMvc
                  .perform(
                      get(ACTIVE_SESSION_PATH)
                          .header(HttpHeaders.AUTHORIZATION, "Bearer " + secondDeviceTokenA))
                  .andReturn()
                  .getResponse()
                  .getStatus();
            };
        Future<Integer> future1 = executor.submit(device1Task);
        Future<Integer> future2 = executor.submit(device2Task);
        startLatch.countDown();
        assertThat(future1.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(future2.get(15, TimeUnit.SECONDS)).isEqualTo(200);
      }
    } finally {
      executor.shutdownNow();
    }

    Integer pendingBacklogBeforeDrain =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_session_outbox "
                + "WHERE session_id = ? AND status = 'PENDING'",
            Integer.class,
            sessionIdA);
    drainOutbox();

    // then
    Map<String, Object> finalSessionA = fetchSessionRow(sessionIdA);
    long finalVersionA = ((Number) finalSessionA.get("event_version")).longValue();
    Integer remainingPendingAfterDrain =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_session_outbox "
                + "WHERE session_id = ? AND status <> 'COMPLETED'",
            Integer.class,
            sessionIdA);
    assertThat(pendingBacklogBeforeDrain).isEqualTo(expectedTotalPolls);
    assertThat(finalVersionA).isEqualTo(initialVersionA + expectedTotalPolls);
    assertThat(toEpochMillis(finalSessionA.get("last_seen_at")))
        .isEqualTo(lastPollAt.toEpochMilli());
    assertThat(toEpochMillis(finalSessionA.get("updated_at"))).isEqualTo(initialUpdatedAtA);
    assertThat(remainingPendingAfterDrain).isZero();
    Map<Object, Object> finalRedisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(finalRedisHashA.get("last_seen_at"))
        .isEqualTo(Long.toString(lastPollAt.toEpochMilli()));
    assertThat(finalRedisHashA.get("recovery_deadline_at"))
        .isEqualTo(Long.toString(lastPollAt.toEpochMilli() + 300_000L));
    assertThat(finalRedisHashA.get("event_version")).isEqualTo(Long.toString(finalVersionA));
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-32: AWAITING_EXTENSION 동시 연장 2건은 1건만 200·나머지는 409로 거부하고 응답 손실 후 즉시 재시도도 409로 거부한다")
  void allowsSingleConcurrentExtensionAndRejectsImmediateRetryWith409() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 1, 5, 1, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    Instant awaitingAt = BASE_NOW.plusSeconds(60);
    clock.set(awaitingAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));
    drainOutbox();

    Instant extendAt = BASE_NOW.plusSeconds(70);
    clock.set(extendAt);
    String requestBody = objectMapper.writeValueAsString(Map.of("extensionMinute", 5));
    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch startLatch = new CountDownLatch(1);

    // when
    try {
      Callable<StartOutcome> extendTask =
          () -> {
            assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
            MvcResult result =
                mockMvc
                    .perform(
                        post(EXTENSION_PATH, sessionIdA)
                            .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andReturn();
            int status = result.getResponse().getStatus();
            JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
            return new StartOutcome(status, body.path("error").path("code").asText(""), "");
          };
      Future<StartOutcome> future1 = executor.submit(extendTask);
      Future<StartOutcome> future2 = executor.submit(extendTask);
      startLatch.countDown();
      List<StartOutcome> outcomes =
          List.of(future1.get(15, TimeUnit.SECONDS), future2.get(15, TimeUnit.SECONDS));

      // then
      assertThat(outcomes.stream().filter(outcome -> outcome.status() == 200).count()).isEqualTo(1);
      assertThat(
              outcomes.stream()
                  .filter(
                      outcome ->
                          outcome.status() == 409
                              && "FOCUS_SESSION_EXTENSION_CONFLICT".equals(outcome.errorCode()))
                  .count())
          .isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }

    drainOutbox();
    Map<String, Object> afterExtendSessionA = fetchSessionRow(sessionIdA);
    List<Map<String, Object>> roundsAfterExtend = fetchRoundRows(sessionIdA);
    List<Map<String, Object>> intervalsAfterExtend = fetchIntervalRows(sessionIdA);
    int outboxCountAfterExtend = countOutboxRows(sessionIdA);
    assertThat(afterExtendSessionA.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) roundsAfterExtend.get(0).get("planned_focus_seconds")).intValue())
        .isEqualTo(360);
    assertThat(intervalsAfterExtend.stream().filter(row -> row.get("ended_at") == null).count())
        .isEqualTo(1);

    // when
    clock.set(extendAt.plusSeconds(5));
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(afterExtendSessionA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxCountAfterExtend);
    Map<Object, Object> redisHashA = redisTemplate.opsForHash().entries(hashKey(sessionIdA));
    assertThat(redisHashA.get("last_seen_at")).isEqualTo(Long.toString(extendAt.toEpochMilli()));
    assertThat(redisHashA.get("event_version"))
        .isEqualTo(Long.toString(((Number) afterExtendSessionA.get("event_version")).longValue()));
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-32: 다음 AWAITING_EXTENSION 도달 후 동일 연장 본문 재전송은 새 연장으로 200 처리되고 분 범위·누적 초 오버플로는 400으로 거부한다")
  void processesDelayedExtensionResendAtNextAwaitingAndRejectsRangeAndOverflowWith400()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 1, 5, 1, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    String sameBody = objectMapper.writeValueAsString(Map.of("extensionMinute", 5));

    clock.set(BASE_NOW.plusSeconds(60));
    fetchActiveSession(accountA);
    clock.set(BASE_NOW.plusSeconds(70));
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(sameBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").doesNotExist());

    clock.set(BASE_NOW.plusSeconds(220));
    fetchActiveSession(accountA);
    Instant nextAwaitingAt = BASE_NOW.plusSeconds(370);
    clock.set(nextAwaitingAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));
    drainOutbox();

    // when
    Instant delayedResendAt = BASE_NOW.plusSeconds(380);
    clock.set(delayedResendAt);
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(sameBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());
    drainOutbox();

    // then
    Map<String, Object> afterSecondExtend = fetchSessionRow(sessionIdA);
    assertThat(afterSecondExtend.get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) fetchRoundRows(sessionIdA).get(0).get("planned_focus_seconds")).intValue())
        .isEqualTo(660);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)).get("last_seen_at"))
        .isEqualTo(Long.toString(delayedResendAt.toEpochMilli()));

    // when
    clock.set(BASE_NOW.plusSeconds(530));
    fetchActiveSession(accountA);
    Instant thirdAwaitingAt = BASE_NOW.plusSeconds(680);
    clock.set(thirdAwaitingAt);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));
    drainOutbox();

    Map<String, Object> beforeInvalidSessionA = fetchSessionRow(sessionIdA);
    int beforeInvalidOutboxCount = countOutboxRows(sessionIdA);
    clock.set(BASE_NOW.plusSeconds(690));

    for (int invalidMinute : List.of(0, -1, 35_791_395, 35_791_384)) {
      mockMvc
          .perform(
              post(EXTENSION_PATH, sessionIdA)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(Map.of("extensionMinute", invalidMinute))))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(beforeInvalidSessionA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(beforeInvalidOutboxCount);
    assertThat(((Number) fetchRoundRows(sessionIdA).get(0).get("planned_focus_seconds")).intValue())
        .isEqualTo(660);
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName("BE-EDGE-42: 생성·상태 변경 커밋 후 응답 손실 재전송은 이미 커밋된 원본을 보존하고 409로 거부하며 GET으로 원본을 확인한다")
  void preservesCommittedSessionAndReturns409OnRetryAfterResponseLossForCreateAndStatus()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    String createBody =
        objectMapper.writeValueAsString(
            Map.of("focusMinutes", 25, "breakMinutes", 5, "repeatCount", 2));

    // when
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    drainOutbox();
    Map<String, Object> createdSessionA = fetchSessionRow(sessionIdA);
    int outboxAfterCreate = countOutboxRows(sessionIdA);

    clock.set(BASE_NOW.plusSeconds(10));
    mockMvc
        .perform(
            post(FOCUS_SESSIONS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_ALREADY_ACTIVE"));

    // then
    assertThat(countSessionsByUserId(accountA.userId())).isEqualTo(1);
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(createdSessionA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(outboxAfterCreate);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"));
    drainOutbox();

    // when
    clock.set(BASE_NOW.plusSeconds(60));
    updateSessionStatus(accountA, sessionIdA, "PAUSE");
    drainOutbox();
    Map<String, Object> pausedSessionA = fetchSessionRow(sessionIdA);

    clock.set(BASE_NOW.plusSeconds(65));
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(pausedSessionA);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.session.phaseRemainingSeconds").value(1440));
    drainOutbox();

    // when
    clock.set(BASE_NOW.plusSeconds(120));
    updateSessionStatus(accountA, sessionIdA, "RESUME");
    drainOutbox();
    Map<String, Object> resumedSessionA = fetchSessionRow(sessionIdA);

    clock.set(BASE_NOW.plusSeconds(125));
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "RESUME"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(resumedSessionA);

    // when
    clock.set(BASE_NOW.plusSeconds(180));
    updateSessionStatus(accountA, sessionIdA, "STOP");
    drainOutbox();
    Map<String, Object> stoppedSessionA = fetchSessionRow(sessionIdA);

    clock.set(BASE_NOW.plusSeconds(185));
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "STOP"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(stoppedSessionA);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session").doesNotExist());
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("STOPPED"));

    // when
    clock.set(BASE_NOW.plusSeconds(200));
    String sessionIdA2 = startSession(accountA, 1, 5, 1, null);
    clock.set(BASE_NOW.plusSeconds(260));
    fetchActiveSession(accountA);
    clock.set(BASE_NOW.plusSeconds(270));
    updateSessionStatus(accountA, sessionIdA2, "COMPLETE");
    drainOutbox();
    Map<String, Object> completedSessionA2 = fetchSessionRow(sessionIdA2);

    clock.set(BASE_NOW.plusSeconds(275));
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA2)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "COMPLETE"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

    // then
    assertThat(fetchSessionRow(sessionIdA2)).isEqualTo(completedSessionA2);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA2))).isEmpty();
    mockMvc
        .perform(
            get(SESSION_DETAIL_PATH, sessionIdA2)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName("BE-EDGE-42: 연장 커밋 후 응답 손실 재전송은 FOCUSING 중 409로 거부하고 다음 대기 도달 후 지연 재전송은 새 연장으로 처리한다")
  void rejectsImmediateExtensionRetryWith409AndAppliesDelayedRetryAtNextAwaitingAfterResponseLoss()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 1, 5, 1, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    String extendBody = objectMapper.writeValueAsString(Map.of("extensionMinute", 5));

    clock.set(BASE_NOW.plusSeconds(60));
    fetchActiveSession(accountA);
    Instant firstExtendAt = BASE_NOW.plusSeconds(70);
    clock.set(firstExtendAt);
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(extendBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").doesNotExist());
    drainOutbox();
    Map<String, Object> afterFirstExtend = fetchSessionRow(sessionIdA);

    // when
    clock.set(firstExtendAt.plusSeconds(3));
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(extendBody))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"));

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(afterFirstExtend);
    assertThat(((Number) fetchRoundRows(sessionIdA).get(0).get("planned_focus_seconds")).intValue())
        .isEqualTo(360);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("FOCUSING"));

    // when
    clock.set(BASE_NOW.plusSeconds(220));
    fetchActiveSession(accountA);
    clock.set(BASE_NOW.plusSeconds(370));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));

    Instant secondExtendAt = BASE_NOW.plusSeconds(380);
    clock.set(secondExtendAt);
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(extendBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").doesNotExist());
    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdA).get("status")).isEqualTo("FOCUSING");
    assertThat(((Number) fetchRoundRows(sessionIdA).get(0).get("planned_focus_seconds")).intValue())
        .isEqualTo(660);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA)).get("last_seen_at"))
        .isEqualTo(Long.toString(secondExtendAt.toEpochMilli()));
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName("BE-EDGE-43: last_seen+299.999초에는 status·extension·todo 연결 변경 API가 모두 200으로 정상 반영된다")
  void allowsMutationApisAt299999MsBeforeDeadlineAndUpdatesContact() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountStatus = createActiveAccount();
    TestAccount accountExtend = createActiveAccount();
    TestAccount accountTodo = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String statusSessionId = startSession(accountStatus, 25, 5, 2, null);
    String extendSessionId = startSession(accountExtend, 1, 5, 1, null);
    String todoSessionId = startSession(accountTodo, 25, 5, 2, null);
    long todoId = createTodo(accountTodo.userId(), "만료 직전 연결 할 일");
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);
    Map<Object, Object> beforeRedisHashB = redisTemplate.opsForHash().entries(hashKey(sessionIdB));

    Instant statusLastSeen = BASE_NOW;
    Instant todoLastSeen = BASE_NOW;
    Instant extendLastSeen = BASE_NOW.plusSeconds(60);
    clock.set(extendLastSeen);
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExtend)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));
    drainOutbox();

    // when
    Instant statusAt = statusLastSeen.plusMillis(299_999L);
    clock.set(statusAt);
    mockMvc
        .perform(
            patch(STATUS_PATH, statusSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountStatus))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PAUSED"));

    Instant todoAt = todoLastSeen.plusMillis(299_999L);
    clock.set(todoAt);
    mockMvc
        .perform(
            patch(LINK_TODO_PATH, todoSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountTodo))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", todoId))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    Instant extendAt = extendLastSeen.plusMillis(299_999L);
    clock.set(extendAt);
    mockMvc
        .perform(
            post(EXTENSION_PATH, extendSessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountExtend))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").doesNotExist());

    drainOutbox();

    // then
    assertThat(fetchSessionRow(statusSessionId).get("status")).isEqualTo("PAUSED");
    assertThat(toEpochMillis(fetchSessionRow(statusSessionId).get("last_seen_at")))
        .isEqualTo(statusAt.toEpochMilli());
    assertThat(redisTemplate.opsForHash().entries(hashKey(statusSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(statusAt.toEpochMilli()));

    assertThat(fetchSessionRow(todoSessionId).get("todo_id")).isEqualTo(todoId);
    assertThat(toEpochMillis(fetchSessionRow(todoSessionId).get("last_seen_at")))
        .isEqualTo(todoAt.toEpochMilli());
    assertThat(redisTemplate.opsForHash().entries(hashKey(todoSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(todoAt.toEpochMilli()));

    assertThat(fetchSessionRow(extendSessionId).get("status")).isEqualTo("FOCUSING");
    assertThat(toEpochMillis(fetchSessionRow(extendSessionId).get("last_seen_at")))
        .isEqualTo(extendAt.toEpochMilli());
    assertThat(redisTemplate.opsForHash().entries(hashKey(extendSessionId)).get("last_seen_at"))
        .isEqualTo(Long.toString(extendAt.toEpochMilli()));

    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdB))).isEqualTo(beforeRedisHashB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-43: last_seen+300.000초·300.001초에는 정산과 삭제 Outbox 저장 후 active는 200 null, 변경 API는 각 409로 거부한다")
  void settlesAndRejectsMutationApisAt300000MsAnd300001MsWithDeleteOutbox() throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountB = createActiveAccount();
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();
    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);

    // when & then
    for (long offsetMillis : List.of(300_000L, 300_001L)) {
      clock.set(BASE_NOW);
      TestAccount accountActive = createActiveAccount();
      TestAccount accountStatus = createActiveAccount();
      TestAccount accountExtend = createActiveAccount();
      TestAccount accountTodo = createActiveAccount();

      String activeSessionId = startSession(accountActive, 25, 5, 2, null);
      String statusSessionId = startSession(accountStatus, 25, 5, 2, null);
      String extendSessionId = startSession(accountExtend, 1, 5, 1, null);
      String todoSessionId = startSession(accountTodo, 25, 5, 2, null);
      long todoId = createTodo(accountTodo.userId(), "만료 경계 연결 거부 할 일");
      drainOutbox();

      Instant extendLastSeen = BASE_NOW.plusSeconds(60);
      clock.set(extendLastSeen);
      mockMvc
          .perform(
              get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountExtend)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.session.status").value("AWAITING_EXTENSION"));
      drainOutbox();

      Instant baseBoundaryAt = BASE_NOW.plusMillis(offsetMillis);
      clock.set(baseBoundaryAt);
      mockMvc
          .perform(
              get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountActive)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.session").doesNotExist());

      mockMvc
          .perform(
              patch(STATUS_PATH, statusSessionId)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountStatus))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("action", "PAUSE"))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.error.code").value("INVALID_FOCUS_SESSION_STATE"));

      mockMvc
          .perform(
              patch(LINK_TODO_PATH, todoSessionId)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountTodo))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("todoId", todoId))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_TODO_LINK_CONFLICT"));

      clock.set(extendLastSeen.plusMillis(offsetMillis));
      mockMvc
          .perform(
              post(EXTENSION_PATH, extendSessionId)
                  .header(HttpHeaders.AUTHORIZATION, bearer(accountExtend))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 5))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.error.code").value("FOCUS_SESSION_EXTENSION_CONFLICT"));

      drainOutbox();

      assertThat(fetchSessionRow(activeSessionId).get("status")).isEqualTo("STOPPED");
      assertThat(countDeleteOutboxRows(activeSessionId)).isEqualTo(1);
      assertThat(redisTemplate.opsForHash().entries(hashKey(activeSessionId))).isEmpty();

      assertThat(fetchSessionRow(statusSessionId).get("status")).isEqualTo("STOPPED");
      assertThat(countDeleteOutboxRows(statusSessionId)).isEqualTo(1);
      assertThat(redisTemplate.opsForHash().entries(hashKey(statusSessionId))).isEmpty();

      Map<String, Object> expiredTodoSession = fetchSessionRow(todoSessionId);
      assertThat(expiredTodoSession.get("status")).isEqualTo("STOPPED");
      assertThat(expiredTodoSession.get("todo_id")).isNull();
      assertThat(countDeleteOutboxRows(todoSessionId)).isEqualTo(1);
      assertThat(redisTemplate.opsForHash().entries(hashKey(todoSessionId))).isEmpty();

      assertThat(fetchSessionRow(extendSessionId).get("status")).isEqualTo("COMPLETED");
      assertThat(countDeleteOutboxRows(extendSessionId)).isEqualTo(1);
      assertThat(redisTemplate.opsForHash().entries(hashKey(extendSessionId))).isEmpty();
    }

    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  @Test
  @DisplayName("BE-EDGE-43: 실패한 인증·입력 오류 및 타 기능 GET 요청은 복구 기한을 연장하지 않아 원래 tL+300초에 만료된다")
  void doesNotExtendRecoveryDeadlineOnFailedAuthInvalidInputOrUnrelatedGetRequests()
      throws Exception {
    // given
    clock.set(BASE_NOW);
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String sessionIdA = startSession(accountA, 25, 5, 2, null);
    String sessionIdB = startSession(accountB, 25, 5, 2, null);
    drainOutbox();

    Map<String, Object> beforeSessionA = fetchSessionRow(sessionIdA);
    int beforeOutboxCountA = countOutboxRows(sessionIdA);
    Map<String, Object> beforeSessionB = fetchSessionRow(sessionIdB);

    // when
    clock.set(BASE_NOW.plusSeconds(200));
    mockMvc.perform(get(ACTIVE_SESSION_PATH)).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", "INVALID"))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    mockMvc
        .perform(
            post(EXTENSION_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("extensionMinute", 0))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    mockMvc
        .perform(
            patch(LINK_TODO_PATH, sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", 0))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    mockMvc
        .perform(get("/api/v1/todos").header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get(SESSION_LIST_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("period", "WEEK")
                .param("date", "2026-10-13"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get(STATISTICS_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(accountA))
                .param("period", "DAY")
                .param("date", "2026-10-13"))
        .andExpect(status().isOk());

    // then
    assertThat(fetchSessionRow(sessionIdA)).isEqualTo(beforeSessionA);
    assertThat(countOutboxRows(sessionIdA)).isEqualTo(beforeOutboxCountA);

    // when
    clock.set(BASE_NOW.plusMillis(300_000L));
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(accountA)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session").doesNotExist());
    drainOutbox();

    // then
    assertThat(fetchSessionRow(sessionIdA).get("status")).isEqualTo("STOPPED");
    assertThat(countDeleteOutboxRows(sessionIdA)).isEqualTo(1);
    assertThat(redisTemplate.opsForHash().entries(hashKey(sessionIdA))).isEmpty();
    assertThat(fetchSessionRow(sessionIdB)).isEqualTo(beforeSessionB);
  }

  private static int computeRedisClusterSlot(String key) {
    int start = key.indexOf('{');
    String target = key;
    if (start >= 0) {
      int end = key.indexOf('}', start + 1);
      if (end > start + 1) {
        target = key.substring(start + 1, end);
      }
    }
    int crc = 0;
    byte[] bytes = target.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    for (byte value : bytes) {
      crc ^= (value & 0xFF) << 8;
      for (int bit = 0; bit < 8; bit++) {
        if ((crc & 0x8000) != 0) {
          crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
        } else {
          crc = (crc << 1) & 0xFFFF;
        }
      }
    }
    return crc % 16384;
  }

  private Callable<StartOutcome> concurrentStatusTask(
      CountDownLatch startLatch, TestAccount account, String sessionId, String action) {
    return () -> {
      assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
      MvcResult result =
          mockMvc
              .perform(
                  patch(STATUS_PATH, sessionId)
                      .header(HttpHeaders.AUTHORIZATION, bearer(account))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(objectMapper.writeValueAsString(Map.of("action", action))))
              .andReturn();
      int status = result.getResponse().getStatus();
      JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
      return new StartOutcome(
          status,
          body.path("error").path("code").asText(null),
          body.path("data").path("sessionId").asText(null));
    };
  }

  private static void assertIntervalsNonOverlapping(List<Map<String, Object>> intervals) {
    for (int index = 0; index < intervals.size() - 1; index++) {
      Object currentEnded = intervals.get(index).get("ended_at");
      Object nextStarted = intervals.get(index + 1).get("started_at");
      assertThat(currentEnded).isNotNull();
      assertThat(toEpochMillis(currentEnded)).isLessThanOrEqualTo(toEpochMillis(nextStarted));
    }
  }

  private void runOutboxWorkerOnce() {
    List<FocusSessionOutboxClaim> claims = claimService.claimBatch();
    for (FocusSessionOutboxClaim claim : claims) {
      try {
        deliveryService.deliver(claim);
      } catch (RuntimeException exception) {
        retryService.recordFailure(claim, exception.getClass().getSimpleName());
      }
    }
  }

  private Map<String, Object> fetchOutboxDetailRow(String sessionId, long eventVersion) {
    return jdbcTemplate.queryForMap(
        "SELECT outbox_id, session_id, event_type, event_version, payload, status, "
            + "retry_count, next_retry_at, claim_token, lease_until, processed_at, last_error "
            + "FROM focus_session_outbox WHERE session_id = ? AND event_version = ?",
        sessionId,
        eventVersion);
  }

  private PreparedSessionFixture prepareLongBreakRestingFixture() throws Exception {
    clock.set(BASE_NOW);
    TestAccount account = createActiveAccount();
    String sessionId = startSession(account, 1, 10, 2, null);
    clock.set(BASE_NOW.plusSeconds(65));
    fetchActiveSession(account);
    return new PreparedSessionFixture(account, sessionId);
  }

  private String saveEndedSessionFixture(
      String userId,
      Long todoId,
      FocusSessionStatus status,
      LocalDateTime startedAtUtc,
      LocalDateTime endedAtUtc,
      long focusSeconds) {
    String sessionId = "session_" + java.util.UUID.randomUUID().toString().replace("-", "");
    FocusSession session = new FocusSession(sessionId, userId, todoId, 1, 1500, 300, startedAtUtc);
    ReflectionTestUtils.setField(session, "status", status);
    ReflectionTestUtils.setField(session, "updatedAt", endedAtUtc);
    ReflectionTestUtils.setField(session, "lastSeenAt", endedAtUtc);
    focusSessionRepository.saveAndFlush(session);

    FocusRound round = new FocusRound(sessionId, 1, 1500, 300, startedAtUtc);
    if (status == FocusSessionStatus.COMPLETED) {
      ReflectionTestUtils.setField(round, "focusCompletedAt", endedAtUtc);
    }
    ReflectionTestUtils.setField(round, "endedAt", endedAtUtc);
    FocusRound savedRound = focusRoundRepository.saveAndFlush(round);
    saveClosedInterval(
        savedRound.getId(),
        FocusIntervalKind.FOCUS,
        startedAtUtc,
        startedAtUtc.plusSeconds(focusSeconds));
    return sessionId;
  }

  private long insertReflection(String sessionId, int focusScore, String note) {
    LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    jdbcTemplate.update(
        "INSERT INTO focus_reflections (session_id, focus_score, other_distraction, note, "
            + "created_at, updated_at) VALUES (?, ?, NULL, ?, ?, ?)",
        sessionId,
        focusScore,
        note,
        nowUtc,
        nowUtc);
    Long recordId =
        jdbcTemplate.queryForObject(
            "SELECT focus_reflections_id FROM focus_reflections WHERE session_id = ?",
            Long.class,
            sessionId);
    return recordId == null ? -1L : recordId;
  }

  private void saveClosedInterval(
      Long roundId, FocusIntervalKind kind, LocalDateTime startedAt, LocalDateTime endedAt) {
    FocusInterval interval = new FocusInterval(roundId, kind, startedAt);
    ReflectionTestUtils.setField(interval, "endedAt", endedAt);
    focusIntervalRepository.saveAndFlush(interval);
  }

  private PreparedSessionFixture prepareActiveStateFixture(String targetState) throws Exception {
    clock.set(BASE_NOW);
    TestAccount account = createActiveAccount();
    if ("FOCUSING".equals(targetState)) {
      String sessionId = startSession(account, 25, 5, 2, null);
      return new PreparedSessionFixture(account, sessionId);
    }
    if ("PAUSED".equals(targetState)) {
      String sessionId = startSession(account, 25, 5, 2, null);
      clock.set(BASE_NOW.plus(Duration.ofSeconds(10)));
      updateSessionStatus(account, sessionId, "PAUSE");
      return new PreparedSessionFixture(account, sessionId);
    }
    if ("RESTING".equals(targetState)) {
      String sessionId = startSession(account, 1, 5, 2, null);
      clock.set(BASE_NOW.plus(Duration.ofSeconds(65)));
      fetchActiveSession(account);
      return new PreparedSessionFixture(account, sessionId);
    }
    if ("AWAITING_EXTENSION".equals(targetState)) {
      String sessionId = startSession(account, 1, 0, 1, null);
      clock.set(BASE_NOW.plus(Duration.ofSeconds(65)));
      fetchActiveSession(account);
      return new PreparedSessionFixture(account, sessionId);
    }
    throw new IllegalArgumentException("Unsupported active state: " + targetState);
  }

  private Callable<StartOutcome> concurrentStartTask(
      CountDownLatch startLatch, String accessToken, String requestBody) {
    return () -> {
      assertThat(startLatch.await(10, TimeUnit.SECONDS)).isTrue();
      MvcResult result =
          mockMvc
              .perform(
                  post(FOCUS_SESSIONS_PATH)
                      .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(requestBody))
              .andReturn();
      int status = result.getResponse().getStatus();
      JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
      return new StartOutcome(
          status,
          body.path("error").path("code").asText(""),
          body.path("data").path("sessionId").asText(""));
    };
  }

  private void fetchActiveSession(TestAccount account) throws Exception {
    mockMvc
        .perform(get(ACTIVE_SESSION_PATH).header(HttpHeaders.AUTHORIZATION, bearer(account)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));
  }

  private String issueAdditionalDeviceToken(String userId) {
    Instant now = clock.instant();
    LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
    LoginSession secondSession =
        loginSessionRepository.saveAndFlush(new LoginSession(userId, nowUtc, nowUtc.plusDays(7)));
    return accessTokenProvider.issue(userId, secondSession.getId(), now.plusSeconds(3600));
  }

  private void updateSessionStatus(TestAccount account, String sessionId, String action)
      throws Exception {
    mockMvc
        .perform(
            patch(STATUS_PATH, sessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(account))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("action", action))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));
  }

  private int countOutboxRows(String sessionId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_session_outbox WHERE session_id = ?",
            Integer.class,
            sessionId);
    return count == null ? 0 : count;
  }

  private int countSessionsByUserId(String userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_sessions WHERE users_id = ?", Integer.class, userId);
    return count == null ? 0 : count;
  }

  private String startSession(
      TestAccount account, int focusMinutes, int breakMinutes, int repeatCount, Long todoId)
      throws Exception {
    Map<String, Object> body = new java.util.HashMap<>();
    body.put("focusMinutes", focusMinutes);
    body.put("breakMinutes", breakMinutes);
    body.put("repeatCount", repeatCount);
    if (todoId != null) {
      body.put("todoId", todoId);
    }
    MvcResult result =
        mockMvc
            .perform(
                post(FOCUS_SESSIONS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(account))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.sessionId").isString())
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsString())
        .path("data")
        .path("sessionId")
        .asText();
  }

  private long createTodo(String userId, String title) {
    LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    Todo saved =
        todoRepository.saveAndFlush(
            new Todo(
                userId,
                title,
                "전공",
                TodoPriority.HIGH,
                LocalDate.of(2026, 10, 13),
                60,
                null,
                null,
                nowUtc));
    return saved.getId();
  }

  private void drainOutbox() {
    List<FocusSessionOutboxClaim> claims = claimService.claimBatch();
    while (!claims.isEmpty()) {
      for (FocusSessionOutboxClaim claim : claims) {
        deliveryService.deliver(claim);
      }
      claims = claimService.claimBatch();
    }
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

  private Map<String, Object> fetchOutboxRow(String sessionId, long eventVersion) {
    return jdbcTemplate.queryForMap(
        "SELECT outbox_id, session_id, event_type, event_version, payload, status, "
            + "retry_count, processed_at, last_error "
            + "FROM focus_session_outbox WHERE session_id = ? AND event_version = ?",
        sessionId,
        eventVersion);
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

  private static long toEpochMillis(Object dbTimestamp) {
    if (dbTimestamp instanceof Timestamp timestamp) {
      return timestamp.toLocalDateTime().toInstant(ZoneOffset.UTC).toEpochMilli();
    }
    if (dbTimestamp instanceof LocalDateTime localDateTime) {
      return localDateTime.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
    throw new IllegalArgumentException("Unsupported timestamp value: " + dbTimestamp);
  }

  private static String bearer(TestAccount account) {
    return "Bearer " + account.accessToken();
  }

  private static String hashKey(String sessionId) {
    return "focus:session:{" + sessionId + "}";
  }

  private static String versionKey(String sessionId) {
    return "focus:session:version:{" + sessionId + "}";
  }

  private record TestAccount(String userId, String accessToken) {}

  private record StartOutcome(int status, String errorCode, String sessionId) {}

  private record DisallowedTransitionCase(String initialState, String action) {}

  private record PreparedSessionFixture(TestAccount account, String sessionId) {}

  @TestConfiguration(proxyBeanMethods = false)
  static class ClockConfig {
    @Bean
    @Primary
    QaClock qaClock() {
      return new QaClock();
    }
  }

  private static final class QaClock extends Clock {
    private final AtomicReference<Instant> time = new AtomicReference<>(BASE_NOW);

    void set(Instant instant) {
      time.set(instant);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zoneId) {
      InstantSource source = this::instant;
      return source.withZone(zoneId);
    }

    @Override
    public Instant instant() {
      return time.get();
    }
  }
}
