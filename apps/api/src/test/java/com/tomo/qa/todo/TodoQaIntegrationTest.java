package com.tomo.qa.todo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.user.entity.LoginSession;
import com.tomo.user.entity.User;
import com.tomo.user.repository.LoginSessionRepository;
import com.tomo.user.repository.UserRepository;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TodoQaIntegrationTest {
  private static final String PATH = "/api/v1/todos";
  private static final String CATEGORY_PATH = "/api/v1/category";
  private static final ZoneId KST_ZONE = ZoneId.of("Asia/Seoul");

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private AccessTokenProvider accessTokenProvider;
  @Autowired private UserRepository userRepository;
  @Autowired private LoginSessionRepository loginSessionRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private Clock clock;

  @MockitoBean private RedissonClient redissonClient;

  private final List<String> createdUserIds = new ArrayList<>();

  @AfterEach
  void cleanup() {
    for (String userId : createdUserIds) {
      jdbcTemplate.update(
          "DELETE FROM focus_session_outbox WHERE session_id IN "
              + "(SELECT session_id FROM focus_sessions WHERE users_id = ?)",
          userId);
      jdbcTemplate.update(
          "DELETE FROM focus_reflections WHERE session_id IN "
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
      jdbcTemplate.update("DELETE FROM todos WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM category WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM login_sessions WHERE users_id = ?", userId);
      jdbcTemplate.update("DELETE FROM users WHERE users_id = ?", userId);
    }
    createdUserIds.clear();
  }

  @Test
  @DisplayName(
      "BE-12-1: reminderAt 생략 정상 입력으로 To-do 생성 시 data 없이 200을 반환하고 목록·상세·DB에 name 필드로 저장된다")
  void createsTodoWithoutReminderAndReturnsNameFieldInListAndDetail() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    Map<String, Object> requestBody = new HashMap<>();
    requestBody.put("title", "자료구조 2장 학습");
    requestBody.put("name", "전공");
    requestBody.put("priority", "HIGH");
    requestBody.put("dueDate", "2026-12-10");
    requestBody.put("estimatedMinutes", 60);

    // when
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(requestBody)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    List<Map<String, Object>> rowsA =
        jdbcTemplate.queryForList(
            "SELECT todo_id, users_id, title, name, priority, due_date, estimated_minutes, "
                + "reminder_at, reminder_activated_at, completed_at, deleted_at "
                + "FROM todos WHERE users_id = ?",
            accountA.userId());
    assertThat(rowsA).hasSize(1);
    Map<String, Object> rowA = rowsA.get(0);
    long todoIdA = ((Number) rowA.get("todo_id")).longValue();
    assertThat(todoIdA).isPositive();
    assertThat(rowA.get("users_id")).isEqualTo(accountA.userId());
    assertThat(rowA.get("title")).isEqualTo("자료구조 2장 학습");
    assertThat(rowA.get("name")).isEqualTo("전공");
    assertThat(rowA.get("priority")).isEqualTo("HIGH");
    assertThat(toLocalDate(rowA.get("due_date"))).isEqualTo(LocalDate.of(2026, 12, 10));
    assertThat(((Number) rowA.get("estimated_minutes")).intValue()).isEqualTo(60);
    assertThat(rowA.get("reminder_at")).isNull();
    assertThat(rowA.get("reminder_activated_at")).isNull();
    assertThat(rowA.get("completed_at")).isNull();
    assertThat(rowA.get("deleted_at")).isNull();

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].title").value("자료구조 2장 학습"))
        .andExpect(jsonPath("$.data.todo[0].name").value("전공"))
        .andExpect(jsonPath("$.data.todo[0].category").doesNotExist())
        .andExpect(jsonPath("$.data.todo[0].priority").value("HIGH"))
        .andExpect(jsonPath("$.data.todo[0].dueDate").value("2026-12-10"))
        .andExpect(jsonPath("$.data.todo[0].completed").value(false))
        .andExpect(jsonPath("$.data.todo[0].reminderAt").value((Object) null));

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.title").value("자료구조 2장 학습"))
        .andExpect(jsonPath("$.data.name").value("전공"))
        .andExpect(jsonPath("$.data.category").doesNotExist())
        .andExpect(jsonPath("$.data.priority").value("HIGH"))
        .andExpect(jsonPath("$.data.estimatedMinutes").value(60))
        .andExpect(jsonPath("$.data.dueDate").value("2026-12-10"))
        .andExpect(jsonPath("$.data.reminderAt").value((Object) null))
        .andExpect(jsonPath("$.data.completed").value(false));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(0));
    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countB).isZero();
  }

  @Test
  @DisplayName(
      "BE-12-1: 유효한 reminderAt 포함 정상 입력으로 To-do 생성 시 200을 반환하고 UTC 예약 시각을 DB·목록·상세에 일관 저장한다")
  void createsTodoWithValidReminderAtAndStoresUtcReminderConsistentWithApi() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    Instant futureInstant =
        clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    OffsetDateTime kstReminderAt = OffsetDateTime.ofInstant(futureInstant, KST_ZONE);
    LocalDateTime expectedUtcReminderAt = LocalDateTime.ofInstant(futureInstant, ZoneOffset.UTC);

    Map<String, Object> requestBody = new HashMap<>();
    requestBody.put("title", "자료구조 2장 학습");
    requestBody.put("name", "전공");
    requestBody.put("priority", "HIGH");
    requestBody.put("dueDate", "2026-12-10");
    requestBody.put("estimatedMinutes", 60);
    requestBody.put("reminderAt", kstReminderAt.toString());

    // when
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(requestBody)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    List<Map<String, Object>> rowsA =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, name, priority, due_date, estimated_minutes, "
                + "reminder_at, reminder_activated_at, completed_at "
                + "FROM todos WHERE users_id = ?",
            accountA.userId());
    assertThat(rowsA).hasSize(1);
    Map<String, Object> rowA = rowsA.get(0);
    long todoIdA = ((Number) rowA.get("todo_id")).longValue();
    assertThat(rowA.get("title")).isEqualTo("자료구조 2장 학습");
    assertThat(rowA.get("name")).isEqualTo("전공");
    assertThat(toLocalDateTime(rowA.get("reminder_at"))).isEqualTo(expectedUtcReminderAt);
    assertThat(rowA.get("reminder_activated_at")).isNotNull();
    assertThat(rowA.get("completed_at")).isNull();

    MvcResult listResultA =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(1))
            .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
            .andExpect(jsonPath("$.data.todo[0].name").value("전공"))
            .andExpect(jsonPath("$.data.todo[0].category").doesNotExist())
            .andExpect(jsonPath("$.data.todo[0].completed").value(false))
            .andReturn();
    JsonNode listItem =
        objectMapper
            .readTree(listResultA.getResponse().getContentAsString())
            .path("data")
            .path("todo")
            .get(0);
    assertThat(OffsetDateTime.parse(listItem.path("reminderAt").asText()).toInstant())
        .isEqualTo(futureInstant);

    MvcResult detailResultA =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", todoIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.title").value("자료구조 2장 학습"))
            .andExpect(jsonPath("$.data.name").value("전공"))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.estimatedMinutes").value(60))
            .andExpect(jsonPath("$.data.completed").value(false))
            .andReturn();
    JsonNode detailData =
        objectMapper.readTree(detailResultA.getResponse().getContentAsString()).path("data");
    assertThat(OffsetDateTime.parse(detailData.path("reminderAt").asText()).toInstant())
        .isEqualTo(futureInstant);

    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countB).isZero();
  }

  @Test
  @DisplayName(
      "BE-12-1: name 대신 category 키를 보내거나 타 사용자 소유 카테고리만 존재하면 400 INVALID_REQUEST로 거부하고 저장하지 않는다")
  void rejectsCategoryKeyInsteadOfNameAndOtherUsersCategory() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "B전용");

    Map<String, Object> wrongFieldBody = new HashMap<>();
    wrongFieldBody.put("title", "자료구조 2장 학습");
    wrongFieldBody.put("category", "전공");
    wrongFieldBody.put("priority", "HIGH");
    wrongFieldBody.put("dueDate", "2026-12-10");
    wrongFieldBody.put("estimatedMinutes", 60);

    Map<String, Object> otherUserCategoryBody = new HashMap<>();
    otherUserCategoryBody.put("title", "자료구조 2장 학습");
    otherUserCategoryBody.put("name", "B전용");
    otherUserCategoryBody.put("priority", "HIGH");
    otherUserCategoryBody.put("dueDate", "2026-12-10");
    otherUserCategoryBody.put("estimatedMinutes", 60);

    // when
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(wrongFieldBody)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(otherUserCategoryBody)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    // then
    Integer countA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountA.userId());
    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countA).isZero();
    assertThat(countB).isZero();
  }

  @Test
  @DisplayName("BE-12-2: 필수 필드를 하나씩 누락하거나 null로 요청하면 400 INVALID_REQUEST로 거부하고 저장하지 않는다")
  void rejectsMissingOrNullRequiredFieldsOnCreate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    createTodo(accountB, "B 기준 과제", "전공", "HIGH", "2026-12-10", 60);

    List<String> requiredFields =
        List.of("title", "name", "priority", "dueDate", "estimatedMinutes");

    // when
    for (String field : requiredFields) {
      Map<String, Object> omittedBody = validCreatePayload();
      omittedBody.remove(field);
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(omittedBody)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

      Map<String, Object> nullBody = validCreatePayload();
      nullBody.put(field, null);
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(nullBody)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    Integer countA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountA.userId());
    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countA).isZero();
    assertThat(countB).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "BE-12-2: title 1~200·name 1~100 코드포인트 경계와 본인 등록 카테고리를 허용하고 공백·길이초과·미등록 카테고리는 400으로 거부한다")
  void validatesTitleAndCategoryNameCodePointsAndRegistration() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String hundredEmojiCategory = "👑".repeat(100);
    String twoHundredEmojiTitle = "🔥".repeat(200);
    createCategory(accountA, "전공");
    createCategory(accountA, hundredEmojiCategory);
    createCategory(accountB, "B전용");
    createTodo(accountB, "B 기준 과제", "B전용", "MEDIUM", "2026-12-10", 30);

    List<String> invalidTitles =
        List.of(
            "",
            "   ",
            "\u00A0",
            " 제목",
            "제목 ",
            " 제목 ",
            "\t제목",
            "제목\n",
            "가".repeat(201),
            "🔥".repeat(201));
    List<String> invalidCategoryNames =
        List.of(
            "", "   ", "\u00A0", " 전공", "전공 ", "가".repeat(101), "👑".repeat(101), "미등록카테고리", "B전용");

    // when
    for (String invalidTitle : invalidTitles) {
      Map<String, Object> body = validCreatePayload();
      body.put("title", invalidTitle);
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(body)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    for (String invalidCategoryName : invalidCategoryNames) {
      Map<String, Object> body = validCreatePayload();
      body.put("name", invalidCategoryName);
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(body)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    Map<String, Object> boundaryBody = validCreatePayload();
    boundaryBody.put("title", twoHundredEmojiTitle);
    boundaryBody.put("name", hundredEmojiCategory);
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(boundaryBody)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    // then
    List<Map<String, Object>> rowsA =
        jdbcTemplate.queryForList(
            "SELECT title, name FROM todos WHERE users_id = ?", accountA.userId());
    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(rowsA).hasSize(1);
    assertThat(rowsA.get(0).get("title")).isEqualTo(twoHundredEmojiTitle);
    assertThat(rowsA.get(0).get("name")).isEqualTo(hundredEmojiCategory);
    assertThat(countB).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "BE-12-2: estimatedMinutes 0·음수·소수·문자열·int32 초과는 400으로 거부하고 1분·큰 정수·과거 dueDate는 허용한다")
  void validatesEstimatedMinutesAndAllowsOneMinuteLargeMinutesAndPastDueDate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    createTodo(accountB, "B 기준 과제", "전공", "LOW", "2026-12-10", 45);

    List<String> invalidEstimatedMinutesJson =
        List.of("0", "-1", "1.5", "1.0", "\"60\"", "\"abc\"", "2147483648", "-2147483649");

    // when
    for (String invalidMinutes : invalidEstimatedMinutesJson) {
      String rawJson =
          "{"
              + "\"title\":\"자료구조 2장 학습\","
              + "\"name\":\"전공\","
              + "\"priority\":\"HIGH\","
              + "\"dueDate\":\"2026-12-10\","
              + "\"estimatedMinutes\":"
              + invalidMinutes
              + "}";
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(rawJson))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    createTodo(accountA, "최소 1분 과제", "전공", "HIGH", "2020-01-01", 1);
    createTodo(accountA, "장기 학습 과제", "전공", "MEDIUM", "2026-12-10", 10000);
    createTodo(accountA, "낮은 우선순위 과제", "전공", "LOW", "2026-12-10", 30);

    // then
    List<Map<String, Object>> rowsA =
        jdbcTemplate.queryForList(
            "SELECT title, priority, due_date, estimated_minutes FROM todos "
                + "WHERE users_id = ? ORDER BY todo_id ASC",
            accountA.userId());
    assertThat(rowsA).hasSize(3);
    assertThat(rowsA.get(0).get("title")).isEqualTo("최소 1분 과제");
    assertThat(toLocalDate(rowsA.get(0).get("due_date"))).isEqualTo(LocalDate.of(2020, 1, 1));
    assertThat(((Number) rowsA.get(0).get("estimated_minutes")).intValue()).isEqualTo(1);
    assertThat(((Number) rowsA.get(1).get("estimated_minutes")).intValue()).isEqualTo(10000);
    assertThat(rowsA.get(2).get("priority")).isEqualTo("LOW");

    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countB).isEqualTo(1);
  }

  @Test
  @DisplayName("BE-12-2: 잘못된 priority enum 또는 잘못된 dueDate 형식은 400 INVALID_REQUEST로 거부한다")
  void rejectsInvalidPriorityEnumAndInvalidDueDateFormat() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    createTodo(accountB, "B 기준 과제", "전공", "HIGH", "2026-12-10", 60);

    List<String> invalidPayloads =
        List.of(
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"URGENT\",\"dueDate\":\"2026-12-10\",\"estimatedMinutes\":60}",
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"high\",\"dueDate\":\"2026-12-10\",\"estimatedMinutes\":60}",
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"\",\"dueDate\":\"2026-12-10\",\"estimatedMinutes\":60}",
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"HIGH\",\"dueDate\":\"2026-02-30\",\"estimatedMinutes\":60}",
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"HIGH\",\"dueDate\":\"2026-13-01\",\"estimatedMinutes\":60}",
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"HIGH\",\"dueDate\":\"2026/12/10\",\"estimatedMinutes\":60}",
            "{\"title\":\"과제\",\"name\":\"전공\",\"priority\":\"HIGH\",\"dueDate\":\"not-a-date\",\"estimatedMinutes\":60}");

    // when
    for (String rawJson : invalidPayloads) {
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(rawJson))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    Integer countA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountA.userId());
    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countA).isZero();
    assertThat(countB).isEqualTo(1);
  }

  @Test
  @DisplayName("BE-13-1: 알림이 설정된 본인 미완료 To-do 상세 조회 시 원본 DB와 모든 필드가 일치하고 원본이 변경되지 않는다")
  void returnsOwnedIncompleteTodoDetailWithReminderAndPreservesOriginalRow() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    Instant reminderInstant =
        clock.instant().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    OffsetDateTime kstReminderAt = OffsetDateTime.ofInstant(reminderInstant, KST_ZONE);

    createTodoWithReminder(
        accountA, "운영체제 프로세스 정리", "전공", "HIGH", "2026-12-15", 90, kstReminderAt.toString());
    createTodo(accountB, "B 대조군 과제", "전공", "LOW", "2026-12-20", 25);

    Map<String, Object> beforeRowA = findSingleTodoRow(accountA.userId());
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());
    long todoIdA = ((Number) beforeRowA.get("todo_id")).longValue();

    // when
    MvcResult detailResult =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", todoIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andExpect(jsonPath("$.data.title").value("운영체제 프로세스 정리"))
            .andExpect(jsonPath("$.data.name").value("전공"))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.priority").value("HIGH"))
            .andExpect(jsonPath("$.data.estimatedMinutes").value(90))
            .andExpect(jsonPath("$.data.dueDate").value("2026-12-15"))
            .andExpect(jsonPath("$.data.completed").value(false))
            .andReturn();

    // then
    JsonNode detailData =
        objectMapper.readTree(detailResult.getResponse().getContentAsString()).path("data");
    assertThat(detailData.path("title").asText()).isEqualTo(beforeRowA.get("title"));
    assertThat(detailData.path("name").asText()).isEqualTo(beforeRowA.get("name"));
    assertThat(detailData.path("priority").asText()).isEqualTo(beforeRowA.get("priority"));
    assertThat(detailData.path("estimatedMinutes").asInt())
        .isEqualTo(((Number) beforeRowA.get("estimated_minutes")).intValue());
    assertThat(LocalDate.parse(detailData.path("dueDate").asText()))
        .isEqualTo(toLocalDate(beforeRowA.get("due_date")));
    assertThat(OffsetDateTime.parse(detailData.path("reminderAt").asText()).toInstant())
        .isEqualTo(toLocalDateTime(beforeRowA.get("reminder_at")).toInstant(ZoneOffset.UTC));
    assertThat(detailData.path("completed").asBoolean())
        .isEqualTo(beforeRowA.get("completed_at") != null);

    Map<String, Object> afterRowA = findTodoRowById(todoIdA);
    Map<String, Object> afterRowB = findSingleTodoRow(accountB.userId());
    assertThat(afterRowA).isEqualTo(beforeRowA);
    assertThat(afterRowB).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName("BE-13-1: 알림이 없는 본인 미완료 To-do 상세 조회 시 reminderAt을 null로 반환하고 원본을 변경하지 않는다")
  void returnsOwnedIncompleteTodoDetailWithNullReminderAndPreservesOriginalRow() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "교양");
    createCategory(accountB, "교양");

    createTodo(accountA, "철학 에세이 초안 작성", "교양", "MEDIUM", "2026-12-18", 45);
    createTodo(accountB, "B 대조군 과제", "교양", "HIGH", "2026-12-19", 50);

    Map<String, Object> beforeRowA = findSingleTodoRow(accountA.userId());
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());
    long todoIdA = ((Number) beforeRowA.get("todo_id")).longValue();

    // when
    MvcResult detailResult =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", todoIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.title").value("철학 에세이 초안 작성"))
            .andExpect(jsonPath("$.data.name").value("교양"))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.priority").value("MEDIUM"))
            .andExpect(jsonPath("$.data.estimatedMinutes").value(45))
            .andExpect(jsonPath("$.data.dueDate").value("2026-12-18"))
            .andExpect(jsonPath("$.data.completed").value(false))
            .andReturn();

    // then
    JsonNode detailData =
        objectMapper.readTree(detailResult.getResponse().getContentAsString()).path("data");
    assertThat(detailData.has("reminderAt")).isTrue();
    assertThat(detailData.get("reminderAt").isNull()).isTrue();
    assertThat(beforeRowA.get("reminder_at")).isNull();
    assertThat(beforeRowA.get("completed_at")).isNull();

    Map<String, Object> afterRowA = findTodoRowById(todoIdA);
    Map<String, Object> afterRowB = findSingleTodoRow(accountB.userId());
    assertThat(afterRowA).isEqualTo(beforeRowA);
    assertThat(afterRowB).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName("BE-13-1: 완료된 본인 To-do 상세 조회 시 completed=true와 알림 유무별 필드가 원본 DB와 일치하고 원본을 변경하지 않는다")
  void returnsOwnedCompletedTodoDetailWithAndWithoutReminderAndPreservesOriginalRows()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "알고리즘");
    createCategory(accountB, "알고리즘");

    Instant reminderInstant =
        clock.instant().plus(4, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    OffsetDateTime kstReminderAt = OffsetDateTime.ofInstant(reminderInstant, KST_ZONE);

    createTodo(accountA, "완료된 알림 없음 과제", "알고리즘", "LOW", "2026-12-11", 30);
    createTodoWithReminder(
        accountA, "완료된 알림 포함 과제", "알고리즘", "HIGH", "2026-12-12", 120, kstReminderAt.toString());
    createTodo(accountB, "B 미완료 대조군", "알고리즘", "MEDIUM", "2026-12-13", 40);

    List<Map<String, Object>> createdRowsA =
        jdbcTemplate.queryForList(
            "SELECT todo_id FROM todos WHERE users_id = ? ORDER BY todo_id ASC", accountA.userId());
    assertThat(createdRowsA).hasSize(2);
    long noReminderTodoId = ((Number) createdRowsA.get(0).get("todo_id")).longValue();
    long withReminderTodoId = ((Number) createdRowsA.get(1).get("todo_id")).longValue();

    updateTodoCompletion(accountA, noReminderTodoId, true);
    updateTodoCompletion(accountA, withReminderTodoId, true);

    Map<String, Object> beforeNoReminderRow = findTodoRowById(noReminderTodoId);
    Map<String, Object> beforeWithReminderRow = findTodoRowById(withReminderTodoId);
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());

    // when
    MvcResult noReminderDetailResult =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", noReminderTodoId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.title").value("완료된 알림 없음 과제"))
            .andExpect(jsonPath("$.data.name").value("알고리즘"))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.priority").value("LOW"))
            .andExpect(jsonPath("$.data.estimatedMinutes").value(30))
            .andExpect(jsonPath("$.data.dueDate").value("2026-12-11"))
            .andExpect(jsonPath("$.data.completed").value(true))
            .andReturn();

    MvcResult withReminderDetailResult =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", withReminderTodoId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.title").value("완료된 알림 포함 과제"))
            .andExpect(jsonPath("$.data.name").value("알고리즘"))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.priority").value("HIGH"))
            .andExpect(jsonPath("$.data.estimatedMinutes").value(120))
            .andExpect(jsonPath("$.data.dueDate").value("2026-12-12"))
            .andExpect(jsonPath("$.data.completed").value(true))
            .andReturn();

    // then
    JsonNode noReminderData =
        objectMapper
            .readTree(noReminderDetailResult.getResponse().getContentAsString())
            .path("data");
    assertThat(noReminderData.has("reminderAt")).isTrue();
    assertThat(noReminderData.get("reminderAt").isNull()).isTrue();
    assertThat(beforeNoReminderRow.get("completed_at")).isNotNull();
    assertThat(beforeNoReminderRow.get("reminder_at")).isNull();

    JsonNode withReminderData =
        objectMapper
            .readTree(withReminderDetailResult.getResponse().getContentAsString())
            .path("data");
    assertThat(OffsetDateTime.parse(withReminderData.path("reminderAt").asText()).toInstant())
        .isEqualTo(
            toLocalDateTime(beforeWithReminderRow.get("reminder_at")).toInstant(ZoneOffset.UTC));
    assertThat(beforeWithReminderRow.get("completed_at")).isNotNull();

    assertThat(findTodoRowById(noReminderTodoId)).isEqualTo(beforeNoReminderRow);
    assertThat(findTodoRowById(withReminderTodoId)).isEqualTo(beforeWithReminderRow);
    assertThat(findSingleTodoRow(accountB.userId())).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName("BE-13-2: 타 사용자 To-do 상세 조회 시 403 TODO_VIEW_FORBIDDEN을 반환하고 내용을 노출하지 않으며 원본을 보존한다")
  void rejectsOtherUsersTodoDetailWithForbiddenAndDoesNotLeakContent() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B비밀카테고리");

    Instant reminderInstant =
        clock.instant().plus(5, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    OffsetDateTime kstReminderAt = OffsetDateTime.ofInstant(reminderInstant, KST_ZONE);

    createTodo(accountA, "A 본인 과제", "A전공", "LOW", "2026-12-14", 20);
    createTodoWithReminder(
        accountB, "B 비공개 기밀 과제", "B비밀카테고리", "HIGH", "2026-12-25", 75, kstReminderAt.toString());

    Map<String, Object> beforeRowA = findSingleTodoRow(accountA.userId());
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());
    long todoIdB = ((Number) beforeRowB.get("todo_id")).longValue();

    // when
    MvcResult forbiddenResult =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", todoIdB)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.data").doesNotExist())
            .andExpect(jsonPath("$.error.code").value("TODO_VIEW_FORBIDDEN"))
            .andReturn();

    // then
    String responseBody = forbiddenResult.getResponse().getContentAsString();
    assertThat(responseBody)
        .doesNotContain("B 비공개 기밀 과제")
        .doesNotContain("B비밀카테고리")
        .doesNotContain("2026-12-25");

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("B 비공개 기밀 과제"))
        .andExpect(jsonPath("$.data.name").value("B비밀카테고리"));

    assertThat(findSingleTodoRow(accountA.userId())).isEqualTo(beforeRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-13-2: 상세 조회 시 잘못된 todoId 형식은 400 INVALID_TODO_ID, 미존재·삭제 ID는 404 TODO_NOT_FOUND로 거부한다")
  void rejectsInvalidTodoIdAndNonExistentOrDeletedTodoOnDetail() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    createTodo(accountA, "삭제 예정 과제", "전공", "MEDIUM", "2026-12-16", 35);
    createTodo(accountB, "B 대조군 과제", "전공", "HIGH", "2026-12-17", 55);

    long deletedTodoIdA =
        ((Number) findSingleTodoRow(accountA.userId()).get("todo_id")).longValue();
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", deletedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());
    List<String> invalidIds = List.of("abc", "0", "-1");

    // when
    for (String invalidId : invalidIds) {
      mockMvc
          .perform(
              get(PATH + "/{todoId}", invalidId)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_TODO_ID"));
    }

    mockMvc
        .perform(
            get(PATH + "/{todoId}", 999_999_999L)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    mockMvc
        .perform(
            get(PATH + "/{todoId}", deletedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    // then
    assertThat(findSingleTodoRow(accountB.userId())).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-14-1: date·status(TODAY/EXPECTED)·filter(REMINDER/NO_REMINDER) 단독·조합 조건과 본인 미삭제 필터를 정확히 적용한다")
  void filtersTodoListByDateStatusAndReminderAndExcludesDeletedAndOtherUsers() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    LocalDate kstToday = LocalDate.now(KST_ZONE);
    LocalDate yesterday = kstToday.minusDays(1);
    LocalDate tomorrow = kstToday.plusDays(1);
    LocalDate nextWeek = kstToday.plusDays(7);
    String futureReminder =
        OffsetDateTime.ofInstant(
                clock.instant().plus(6, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long yesterdayNoReminderId =
        createTodoAndGetId(accountA, "어제 과제", "전공", "LOW", yesterday.toString(), 20, null);
    long todayWithReminderId =
        createTodoAndGetId(
            accountA, "오늘 알림 과제", "전공", "HIGH", kstToday.toString(), 40, futureReminder);
    long todayDeletedId =
        createTodoAndGetId(accountA, "오늘 삭제 과제", "전공", "HIGH", kstToday.toString(), 15, null);
    long tomorrowNoReminderId =
        createTodoAndGetId(accountA, "내일 일반 과제", "전공", "MEDIUM", tomorrow.toString(), 50, null);
    long nextWeekWithReminderId =
        createTodoAndGetId(
            accountA, "다음주 알림 과제", "전공", "HIGH", nextWeek.toString(), 80, futureReminder);

    createTodoAndGetId(accountB, "B 오늘 과제", "전공", "HIGH", kstToday.toString(), 30, futureReminder);
    createTodoAndGetId(accountB, "B 내일 과제", "전공", "LOW", tomorrow.toString(), 25, null);

    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todayDeletedId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    List<Map<String, Object>> beforeRowsB =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, due_date, updated_at FROM todos WHERE users_id = ? ORDER BY todo_id ASC",
            accountB.userId());

    // when
    MvcResult allResult =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(20))
            .andExpect(jsonPath("$.data.totalElements").value(4))
            .andExpect(jsonPath("$.data.todo[0].name").value("전공"))
            .andExpect(jsonPath("$.data.todo[0].category").doesNotExist())
            .andReturn();

    MvcResult dateOnlyResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("date", tomorrow.toString())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult statusTodayDefaultResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "TODAY")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult statusTodayWithDateResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "TODAY")
                    .param("date", tomorrow.toString())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult statusExpectedDefaultResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(2))
            .andReturn();

    MvcResult statusExpectedWithDateResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("date", tomorrow.toString())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult reminderOnlyResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("filter", "REMINDER")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(2))
            .andReturn();

    MvcResult noReminderOnlyResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("filter", "NO_REMINDER")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(2))
            .andReturn();

    MvcResult expectedWithReminderResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult expectedNoReminderResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "NO_REMINDER")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    // then
    assertThat(extractTodoIds(allResult))
        .containsExactlyInAnyOrder(
            yesterdayNoReminderId,
            todayWithReminderId,
            tomorrowNoReminderId,
            nextWeekWithReminderId);
    assertThat(extractTodoIds(dateOnlyResult)).containsExactly(tomorrowNoReminderId);
    assertThat(extractTodoIds(statusTodayDefaultResult)).containsExactly(todayWithReminderId);
    assertThat(extractTodoIds(statusTodayWithDateResult)).containsExactly(tomorrowNoReminderId);
    assertThat(extractTodoIds(statusExpectedDefaultResult))
        .containsExactlyInAnyOrder(tomorrowNoReminderId, nextWeekWithReminderId);
    assertThat(extractTodoIds(statusExpectedWithDateResult))
        .containsExactly(nextWeekWithReminderId);
    assertThat(extractTodoIds(reminderOnlyResult))
        .containsExactlyInAnyOrder(todayWithReminderId, nextWeekWithReminderId);
    assertThat(extractTodoIds(noReminderOnlyResult))
        .containsExactlyInAnyOrder(yesterdayNoReminderId, tomorrowNoReminderId);
    assertThat(extractTodoIds(expectedWithReminderResult)).containsExactly(nextWeekWithReminderId);
    assertThat(extractTodoIds(expectedNoReminderResult)).containsExactly(tomorrowNoReminderId);

    List<Map<String, Object>> afterRowsB =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, due_date, updated_at FROM todos WHERE users_id = ? ORDER BY todo_id ASC",
            accountB.userId());
    assertThat(afterRowsB).isEqualTo(beforeRowsB);
  }

  @Test
  @DisplayName(
      "BE-14-1: 기본·ESTIMATED_MINUTES·PRIORITY 정렬과 동률 타이브레이커(createdAt·priority·id)를 명세 순서대로 적용한다")
  void sortsTodoListByDefaultEstimatedMinutesAndPriorityWithExactTieBreakers() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "정렬카테고리");
    createCategory(accountB, "정렬카테고리");

    long t0OldHigh30 = createTodoAndGetId(accountA, "T0", "정렬카테고리", "HIGH", "2026-12-20", 30, null);
    long t1OldHigh60 = createTodoAndGetId(accountA, "T1", "정렬카테고리", "HIGH", "2026-12-20", 60, null);
    long t2MidLow30 = createTodoAndGetId(accountA, "T2", "정렬카테고리", "LOW", "2026-12-20", 30, null);
    long t3MidHigh30LowerId =
        createTodoAndGetId(accountA, "T3", "정렬카테고리", "HIGH", "2026-12-20", 30, null);
    long t4MidHigh30HigherId =
        createTodoAndGetId(accountA, "T4", "정렬카테고리", "HIGH", "2026-12-20", 30, null);
    long t5MidMedium15 =
        createTodoAndGetId(accountA, "T5", "정렬카테고리", "MEDIUM", "2026-12-20", 15, null);
    long t6NewLow90 = createTodoAndGetId(accountA, "T6", "정렬카테고리", "LOW", "2026-12-20", 90, null);
    createTodoAndGetId(accountB, "B 정렬 대조군", "정렬카테고리", "HIGH", "2026-12-20", 10, null);

    LocalDateTime t1Time = LocalDateTime.of(2026, 12, 1, 10, 0, 0);
    LocalDateTime t2Time = LocalDateTime.of(2026, 12, 1, 11, 0, 0);
    LocalDateTime t3Time = LocalDateTime.of(2026, 12, 1, 12, 0, 0);
    jdbcTemplate.update(
        "UPDATE todos SET created_at = ? WHERE todo_id IN (?, ?)",
        t1Time,
        t0OldHigh30,
        t1OldHigh60);
    jdbcTemplate.update(
        "UPDATE todos SET created_at = ? WHERE todo_id IN (?, ?, ?, ?)",
        t2Time,
        t2MidLow30,
        t3MidHigh30LowerId,
        t4MidHigh30HigherId,
        t5MidMedium15);
    jdbcTemplate.update("UPDATE todos SET created_at = ? WHERE todo_id = ?", t3Time, t6NewLow90);

    // when
    MvcResult defaultSortResult =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(7))
            .andReturn();

    MvcResult estimatedMinutesSortResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("sort", "ESTIMATED_MINUTES")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(7))
            .andReturn();

    MvcResult prioritySortResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("sort", "PRIORITY")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(7))
            .andReturn();

    // then
    assertThat(extractTodoIds(defaultSortResult))
        .containsExactly(
            t6NewLow90,
            t4MidHigh30HigherId,
            t3MidHigh30LowerId,
            t5MidMedium15,
            t2MidLow30,
            t1OldHigh60,
            t0OldHigh30);
    assertThat(extractTodoIds(estimatedMinutesSortResult))
        .containsExactly(
            t5MidMedium15,
            t4MidHigh30HigherId,
            t3MidHigh30LowerId,
            t2MidLow30,
            t0OldHigh30,
            t1OldHigh60,
            t6NewLow90);
    assertThat(extractTodoIds(prioritySortResult))
        .containsExactly(
            t4MidHigh30HigherId,
            t3MidHigh30LowerId,
            t1OldHigh60,
            t0OldHigh30,
            t5MidMedium15,
            t6NewLow90,
            t2MidLow30);
  }

  @Test
  @DisplayName(
      "BE-14-1: 기본 page=0·size=20과 page=0·size=2 조합 페이지네이션 및 totalElements·name 필드를 일관 반환한다")
  void paginatesTodoListWithDefaultsAndCombinedFilters() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "페이지카테고리");
    createCategory(accountB, "페이지카테고리");

    LocalDate futureDue = LocalDate.now(KST_ZONE).plusDays(5);
    String futureReminder =
        OffsetDateTime.ofInstant(
                clock.instant().plus(8, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long id1 =
        createTodoAndGetId(
            accountA, "과제 1", "페이지카테고리", "LOW", futureDue.toString(), 50, futureReminder);
    long id2 =
        createTodoAndGetId(
            accountA, "과제 2", "페이지카테고리", "HIGH", futureDue.toString(), 10, futureReminder);
    long id3 =
        createTodoAndGetId(
            accountA, "과제 3", "페이지카테고리", "MEDIUM", futureDue.toString(), 30, futureReminder);
    long id4 =
        createTodoAndGetId(
            accountA, "과제 4", "페이지카테고리", "HIGH", futureDue.toString(), 20, futureReminder);
    long id5 =
        createTodoAndGetId(
            accountA, "과제 5", "페이지카테고리", "LOW", futureDue.toString(), 40, futureReminder);
    createTodoAndGetId(
        accountB, "B 과제 1", "페이지카테고리", "HIGH", futureDue.toString(), 5, futureReminder);
    createTodoAndGetId(
        accountB, "B 과제 2", "페이지카테고리", "HIGH", futureDue.toString(), 15, futureReminder);

    // when
    MvcResult defaultPageResult =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "ESTIMATED_MINUTES")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(20))
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andExpect(jsonPath("$.data.todo.length()").value(5))
            .andReturn();

    MvcResult page0Result =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "ESTIMATED_MINUTES")
                    .param("page", "0")
                    .param("size", "2")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andExpect(jsonPath("$.data.todo[0].name").value("페이지카테고리"))
            .andExpect(jsonPath("$.data.todo[0].category").doesNotExist())
            .andReturn();

    MvcResult page1Result =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "ESTIMATED_MINUTES")
                    .param("page", "1")
                    .param("size", "2")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andReturn();

    MvcResult page2Result =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "ESTIMATED_MINUTES")
                    .param("page", "2")
                    .param("size", "2")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(2))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andReturn();

    MvcResult page3Result =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "ESTIMATED_MINUTES")
                    .param("page", "3")
                    .param("size", "2")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(3))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andExpect(jsonPath("$.data.todo.length()").value(0))
            .andReturn();

    // then
    List<Long> expectedOrder = List.of(id2, id4, id3, id5, id1);
    assertThat(extractTodoIds(defaultPageResult)).containsExactlyElementsOf(expectedOrder);
    assertThat(extractTodoIds(page0Result)).containsExactly(id2, id4);
    assertThat(extractTodoIds(page1Result)).containsExactly(id3, id5);
    assertThat(extractTodoIds(page2Result)).containsExactly(id1);
    assertThat(extractTodoIds(page3Result)).isEmpty();
  }

  @Test
  @DisplayName(
      "BE-14-1: page 음수·size 0 이하·잘못된 status/sort/filter/date 쿼리는 400 INVALID_REQUEST로 거부한다")
  void rejectsInvalidListQueryParametersWithBadRequest() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    createTodo(accountA, "A 기준 과제", "전공", "HIGH", "2026-12-20", 30);
    createTodo(accountB, "B 기준 과제", "전공", "LOW", "2026-12-20", 20);

    Map<String, Object> beforeRowA = findSingleTodoRow(accountA.userId());
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());

    List<Map<String, String>> invalidParamSets =
        List.of(
            Map.of("page", "-1"),
            Map.of("size", "0"),
            Map.of("size", "-5"),
            Map.of("status", "PAST"),
            Map.of("sort", "TITLE"),
            Map.of("filter", "ALL"),
            Map.of("date", "2026-02-30"));

    // when
    for (Map<String, String> params : invalidParamSets) {
      MockHttpServletRequestBuilder requestBuilder =
          get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken());
      for (Map.Entry<String, String> entry : params.entrySet()) {
        requestBuilder.param(entry.getKey(), entry.getValue());
      }
      mockMvc
          .perform(requestBuilder)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(findSingleTodoRow(accountA.userId())).isEqualTo(beforeRowA);
    assertThat(findSingleTodoRow(accountB.userId())).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName("BE-14-2: A 목록·필터·정렬·전 페이지 조회에서 B의 To-do ID와 제목이 노출되지 않고 totalElements가 A 기준으로 계산된다")
  void excludesOtherUsersTodosAcrossAllFiltersSortsAndPages() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "공통카테고리");
    createCategory(accountB, "공통카테고리");

    LocalDate kstToday = LocalDate.now(KST_ZONE);
    LocalDate futureDue = kstToday.plusDays(3);
    String futureReminder =
        OffsetDateTime.ofInstant(
                clock.instant().plus(6, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long aTodayReminderId =
        createTodoAndGetId(
            accountA, "A-오늘-알림", "공통카테고리", "MEDIUM", kstToday.toString(), 40, futureReminder);
    long aFutureReminderId =
        createTodoAndGetId(
            accountA, "A-미래-알림", "공통카테고리", "LOW", futureDue.toString(), 50, futureReminder);
    long aFuturePlainId =
        createTodoAndGetId(accountA, "A-미래-일반", "공통카테고리", "HIGH", futureDue.toString(), 60, null);

    long bTodayReminderId =
        createTodoAndGetId(
            accountB, "B-비공개-오늘-알림", "공통카테고리", "HIGH", kstToday.toString(), 5, futureReminder);
    long bFutureReminderId =
        createTodoAndGetId(
            accountB, "B-비공개-미래-알림", "공통카테고리", "HIGH", futureDue.toString(), 10, futureReminder);
    long bFuturePlainId =
        createTodoAndGetId(
            accountB, "B-비공개-미래-일반", "공통카테고리", "HIGH", futureDue.toString(), 15, null);
    long bShortId =
        createTodoAndGetId(accountB, "B-비공개-초단기", "공통카테고리", "HIGH", kstToday.toString(), 1, null);

    List<Long> bIds = List.of(bTodayReminderId, bFutureReminderId, bFuturePlainId, bShortId);
    List<Map<String, Object>> beforeRowsB =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, updated_at FROM todos WHERE users_id = ? ORDER BY todo_id ASC",
            accountB.userId());

    // when
    List<Long> collectedAllPageIdsA = new ArrayList<>();
    for (int page = 0; page <= 2; page++) {
      MvcResult pageResult =
          mockMvc
              .perform(
                  get(PATH)
                      .param("page", String.valueOf(page))
                      .param("size", "2")
                      .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.page").value(page))
              .andExpect(jsonPath("$.data.size").value(2))
              .andExpect(jsonPath("$.data.totalElements").value(3))
              .andReturn();
      assertThat(pageResult.getResponse().getContentAsString()).doesNotContain("B-비공개");
      collectedAllPageIdsA.addAll(extractTodoIds(pageResult));
    }

    MvcResult todayResultA =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "TODAY")
                    .param("sort", "ESTIMATED_MINUTES")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult expectedReminderResultA =
        mockMvc
            .perform(
                get(PATH)
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "PRIORITY")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult datePlainResultA =
        mockMvc
            .perform(
                get(PATH)
                    .param("date", futureDue.toString())
                    .param("filter", "NO_REMINDER")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(1))
            .andReturn();

    MvcResult listResultB =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(4))
            .andReturn();

    // then
    assertThat(collectedAllPageIdsA)
        .containsExactlyInAnyOrder(aTodayReminderId, aFutureReminderId, aFuturePlainId)
        .doesNotContainAnyElementsOf(bIds);
    assertThat(extractTodoIds(todayResultA)).containsExactly(aTodayReminderId);
    assertThat(todayResultA.getResponse().getContentAsString()).doesNotContain("B-비공개");
    assertThat(extractTodoIds(expectedReminderResultA)).containsExactly(aFutureReminderId);
    assertThat(expectedReminderResultA.getResponse().getContentAsString()).doesNotContain("B-비공개");
    assertThat(extractTodoIds(datePlainResultA)).containsExactly(aFuturePlainId);
    assertThat(datePlainResultA.getResponse().getContentAsString()).doesNotContain("B-비공개");
    assertThat(extractTodoIds(listResultB)).containsExactlyInAnyOrderElementsOf(bIds);
    assertThat(listResultB.getResponse().getContentAsString())
        .doesNotContain("A-오늘")
        .doesNotContain("A-미래");

    List<Map<String, Object>> afterRowsB =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, updated_at FROM todos WHERE users_id = ? ORDER BY todo_id ASC",
            accountB.userId());
    assertThat(afterRowsB).isEqualTo(beforeRowsB);
  }

  @Test
  @DisplayName(
      "BE-14-2: B에게 일치 데이터가 있어도 A에 조건 일치 To-do가 없으면 예외 없이 HTTP 200 빈 목록과 totalElements=0을 반환한다")
  void returnsEmptyListWithHttp200WhenAccountHasNoMatchingTodosDespiteOtherUsersData()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountB, "B전용카테고리");

    LocalDate kstToday = LocalDate.now(KST_ZONE);
    LocalDate futureDue = kstToday.plusDays(4);
    String futureReminder =
        OffsetDateTime.ofInstant(
                clock.instant().plus(6, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    createTodoAndGetId(
        accountB, "B-오늘-유일과제", "B전용카테고리", "HIGH", kstToday.toString(), 30, futureReminder);
    createTodoAndGetId(accountB, "B-미래-유일과제", "B전용카테고리", "MEDIUM", futureDue.toString(), 45, null);

    List<Map<String, Object>> beforeRowsB =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, updated_at FROM todos WHERE users_id = ? ORDER BY todo_id ASC",
            accountB.userId());

    List<Map<String, String>> queries =
        List.of(
            Map.of(),
            Map.of("status", "TODAY"),
            Map.of("status", "EXPECTED"),
            Map.of("filter", "REMINDER"),
            Map.of("filter", "NO_REMINDER"),
            Map.of("date", kstToday.toString(), "page", "0", "size", "2"));

    // when
    for (Map<String, String> params : queries) {
      MockHttpServletRequestBuilder requestBuilder =
          get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken());
      for (Map.Entry<String, String> entry : params.entrySet()) {
        requestBuilder.param(entry.getKey(), entry.getValue());
      }
      MvcResult result =
          mockMvc
              .perform(requestBuilder)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.success").value(true))
              .andExpect(jsonPath("$.data.todo.length()").value(0))
              .andExpect(jsonPath("$.data.totalElements").value(0))
              .andReturn();
      assertThat(result.getResponse().getContentAsString())
          .doesNotContain("B-오늘-유일과제")
          .doesNotContain("B-미래-유일과제")
          .doesNotContain("B전용카테고리");
    }

    // then
    Integer countA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM todos WHERE users_id = ?", Integer.class, accountA.userId());
    assertThat(countA).isZero();

    List<Map<String, Object>> afterRowsB =
        jdbcTemplate.queryForList(
            "SELECT todo_id, title, updated_at FROM todos WHERE users_id = ? ORDER BY todo_id ASC",
            accountB.userId());
    assertThat(afterRowsB).isEqualTo(beforeRowsB);
  }

  @Test
  @DisplayName(
      "BE-15-1: 미완료·완료 To-do 부분 수정 및 reminderAt null 해제 시 data 없이 200을 반환하고 상세·목록·연결된 과거 집중 기록과 정합성을 유지한다")
  void
      updatesIncompleteAndCompletedTodosPartiallyClearsReminderAndPreservesLinkedFocusSessionHistory()
          throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "심화");
    createCategory(accountB, "전공");

    Instant initialReminderInstant =
        clock.instant().plus(5, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    String initialReminderKst =
        OffsetDateTime.ofInstant(initialReminderInstant, KST_ZONE).toString();

    long incompleteTodoId =
        createTodoAndGetId(
            accountA, "자료구조 2장 학습", "전공", "HIGH", "2026-12-10", 60, initialReminderKst);
    long completedTodoId =
        createTodoAndGetId(
            accountA, "완료된 과제 원본", "전공", "MEDIUM", "2026-12-11", 40, initialReminderKst);
    updateTodoCompletion(accountA, completedTodoId, true);
    createTodo(accountB, "B 대조군 과제", "전공", "LOW", "2026-12-12", 20);

    LocalDateTime sessionStartUtc = LocalDateTime.of(2026, 12, 1, 2, 0, 0);
    String sessionId =
        seedCompletedFocusSessionWithReflection(
            accountA.userId(), incompleteTodoId, sessionStartUtc, 25, "기존 회고 메모");

    Map<String, Object> beforeCompletedRow = findTodoRowById(completedTodoId);
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());
    List<Map<String, Object>> beforeIntervals =
        jdbcTemplate.queryForList(
            "SELECT i.interval_id, i.kind, i.started_at, i.ended_at "
                + "FROM focus_intervals i JOIN focus_rounds r ON i.round_id = r.round_id "
                + "WHERE r.session_id = ? ORDER BY i.interval_id ASC",
            sessionId);
    List<Map<String, Object>> beforeReflections =
        jdbcTemplate.queryForList(
            "SELECT focus_reflections_id, session_id, note, focus_score, created_at, updated_at "
                + "FROM focus_reflections WHERE session_id = ?",
            sessionId);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}", incompleteTodoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"title\":\"수정된 자료구조 학습\",\"priority\":\"LOW\",\"estimatedMinutes\":90}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    MvcResult afterFirstPatchDetail =
        mockMvc
            .perform(
                get(PATH + "/{todoId}", incompleteTodoId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.title").value("수정된 자료구조 학습"))
            .andExpect(jsonPath("$.data.name").value("전공"))
            .andExpect(jsonPath("$.data.priority").value("LOW"))
            .andExpect(jsonPath("$.data.estimatedMinutes").value(90))
            .andExpect(jsonPath("$.data.dueDate").value("2026-12-10"))
            .andExpect(jsonPath("$.data.completed").value(false))
            .andReturn();

    mockMvc
        .perform(
            patch(PATH + "/{todoId}", incompleteTodoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"심화\",\"dueDate\":\"2026-12-28\",\"reminderAt\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    mockMvc
        .perform(
            patch(PATH + "/{todoId}", completedTodoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"완료 과제 제목 수정\",\"estimatedMinutes\":15}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    // then
    JsonNode firstDetailData =
        objectMapper
            .readTree(afterFirstPatchDetail.getResponse().getContentAsString())
            .path("data");
    assertThat(OffsetDateTime.parse(firstDetailData.path("reminderAt").asText()).toInstant())
        .isEqualTo(initialReminderInstant);

    mockMvc
        .perform(
            get(PATH + "/{todoId}", incompleteTodoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("수정된 자료구조 학습"))
        .andExpect(jsonPath("$.data.name").value("심화"))
        .andExpect(jsonPath("$.data.priority").value("LOW"))
        .andExpect(jsonPath("$.data.estimatedMinutes").value(90))
        .andExpect(jsonPath("$.data.dueDate").value("2026-12-28"))
        .andExpect(jsonPath("$.data.reminderAt").value((Object) null))
        .andExpect(jsonPath("$.data.completed").value(false));

    mockMvc
        .perform(
            get(PATH)
                .param("date", "2026-12-28")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(incompleteTodoId))
        .andExpect(jsonPath("$.data.todo[0].title").value("수정된 자료구조 학습"))
        .andExpect(jsonPath("$.data.todo[0].name").value("심화"))
        .andExpect(jsonPath("$.data.todo[0].priority").value("LOW"))
        .andExpect(jsonPath("$.data.todo[0].reminderAt").value((Object) null));

    Map<String, Object> afterIncompleteRow = findTodoRowById(incompleteTodoId);
    assertThat(afterIncompleteRow.get("reminder_at")).isNull();
    assertThat(afterIncompleteRow.get("reminder_activated_at")).isNull();

    Map<String, Object> afterCompletedRow = findTodoRowById(completedTodoId);
    assertThat(afterCompletedRow.get("title")).isEqualTo("완료 과제 제목 수정");
    assertThat(((Number) afterCompletedRow.get("estimated_minutes")).intValue()).isEqualTo(15);
    assertThat(afterCompletedRow.get("name")).isEqualTo("전공");
    assertThat(afterCompletedRow.get("priority")).isEqualTo("MEDIUM");
    assertThat(afterCompletedRow.get("completed_at"))
        .isEqualTo(beforeCompletedRow.get("completed_at"));

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList/{sessionId}", sessionId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(25))
        .andExpect(jsonPath("$.data.todoTitle").value("수정된 자료구조 학습"));

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList")
                .param("period", "DAY")
                .param("date", "2026-12-01")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.length()").value(1))
        .andExpect(jsonPath("$.data.session[0].sessionId").value(sessionId))
        .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(25))
        .andExpect(jsonPath("$.data.session[0].reflection").value("기존 회고 메모"))
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("수정된 자료구조 학습"));

    List<Map<String, Object>> afterIntervals =
        jdbcTemplate.queryForList(
            "SELECT i.interval_id, i.kind, i.started_at, i.ended_at "
                + "FROM focus_intervals i JOIN focus_rounds r ON i.round_id = r.round_id "
                + "WHERE r.session_id = ? ORDER BY i.interval_id ASC",
            sessionId);
    List<Map<String, Object>> afterReflections =
        jdbcTemplate.queryForList(
            "SELECT focus_reflections_id, session_id, note, focus_score, created_at, updated_at "
                + "FROM focus_reflections WHERE session_id = ?",
            sessionId);
    assertThat(afterIntervals).isEqualTo(beforeIntervals);
    assertThat(afterReflections).isEqualTo(beforeReflections);
    assertThat(findSingleTodoRow(accountB.userId())).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-15-1: 빈 PATCH·reminderAt 외 필드의 null·미등록 또는 타인 카테고리·category 키 수정은 400 INVALID_REQUEST로 거부하고 원본을 보존한다")
  void rejectsNullNonReminderFieldsEmptyPatchAndUnregisteredCategoryOnUpdate() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "B전용");

    String futureReminder =
        OffsetDateTime.ofInstant(
                clock.instant().plus(4, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();
    long todoIdA =
        createTodoAndGetId(accountA, "원본 제목", "전공", "HIGH", "2026-12-15", 60, futureReminder);
    createTodo(accountB, "B 대조군 과제", "B전용", "MEDIUM", "2026-12-16", 30);

    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());

    List<String> invalidPayloads =
        List.of(
            "",
            "{}",
            "{\"title\":null}",
            "{\"name\":null}",
            "{\"priority\":null}",
            "{\"dueDate\":null}",
            "{\"estimatedMinutes\":null}",
            "{\"category\":\"전공\"}",
            "{\"name\":\"미등록카테고리\"}",
            "{\"name\":\"B전용\"}",
            "{\"title\":\" 공백제목 \"}",
            "{\"estimatedMinutes\":0}",
            "{\"estimatedMinutes\":1.5}",
            "{\"estimatedMinutes\":\"60\"}");

    // when
    for (String payload : invalidPayloads) {
      mockMvc
          .perform(
              patch(PATH + "/{todoId}", todoIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(payload))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(findTodoRowById(todoIdA)).isEqualTo(beforeRowA);
    assertThat(findSingleTodoRow(accountB.userId())).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-15-2: 타 사용자 To-do 수정 시 403 TODO_UPDATE_FORBIDDEN을 반환하고 소유자·제목·연결 집중 기록을 변경하지 않는다")
  void rejectsOtherUsersTodoUpdateWithForbiddenAndPreservesOwnerTitleAndLinkedFocusHistory()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B전공");

    String futureReminder =
        OffsetDateTime.ofInstant(
                clock.instant().plus(5, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();
    createTodo(accountA, "A 본인 과제", "A전공", "LOW", "2026-12-14", 20);
    long todoIdB =
        createTodoAndGetId(accountB, "B 원본 과제", "B전공", "HIGH", "2026-12-20", 60, futureReminder);
    String sessionIdB =
        seedCompletedFocusSessionWithReflection(
            accountB.userId(), todoIdB, LocalDateTime.of(2026, 12, 2, 3, 0, 0), 30, "B 집중 회고");

    Map<String, Object> beforeRowA = findSingleTodoRow(accountA.userId());
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    List<Map<String, Object>> beforeIntervalsB =
        jdbcTemplate.queryForList(
            "SELECT i.interval_id, i.kind, i.started_at, i.ended_at "
                + "FROM focus_intervals i JOIN focus_rounds r ON i.round_id = r.round_id "
                + "WHERE r.session_id = ? ORDER BY i.interval_id ASC",
            sessionIdB);
    List<Map<String, Object>> beforeReflectionsB =
        jdbcTemplate.queryForList(
            "SELECT focus_reflections_id, session_id, note, focus_score, created_at, updated_at "
                + "FROM focus_reflections WHERE session_id = ?",
            sessionIdB);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"변조\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_UPDATE_FORBIDDEN"));

    // then
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
    assertThat(findSingleTodoRow(accountA.userId())).isEqualTo(beforeRowA);

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("B 원본 과제"))
        .andExpect(jsonPath("$.data.name").value("B전공"))
        .andExpect(jsonPath("$.data.estimatedMinutes").value(60));

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList/{sessionId}", sessionIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(30))
        .andExpect(jsonPath("$.data.todoTitle").value("B 원본 과제"));

    List<Map<String, Object>> afterIntervalsB =
        jdbcTemplate.queryForList(
            "SELECT i.interval_id, i.kind, i.started_at, i.ended_at "
                + "FROM focus_intervals i JOIN focus_rounds r ON i.round_id = r.round_id "
                + "WHERE r.session_id = ? ORDER BY i.interval_id ASC",
            sessionIdB);
    List<Map<String, Object>> afterReflectionsB =
        jdbcTemplate.queryForList(
            "SELECT focus_reflections_id, session_id, note, focus_score, created_at, updated_at "
                + "FROM focus_reflections WHERE session_id = ?",
            sessionIdB);
    assertThat(afterIntervalsB).isEqualTo(beforeIntervalsB);
    assertThat(afterReflectionsB).isEqualTo(beforeReflectionsB);
  }

  @Test
  @DisplayName("BE-15-2: 존재하지 않거나 소프트 삭제된 To-do 수정 시 404 TODO_NOT_FOUND를 반환하고 타 사용자 데이터를 보존한다")
  void rejectsUpdateOnNonExistentOrDeletedTodoWithNotFound() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long deletedTodoIdA =
        createTodoAndGetId(accountA, "삭제된 과제", "전공", "MEDIUM", "2026-12-18", 30, null);
    createTodo(accountB, "B 대조군 과제", "전공", "HIGH", "2026-12-19", 45);

    mockMvc
        .perform(
            delete(PATH + "/{todoId}", deletedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    Map<String, Object> beforeDeletedRowA = findTodoRowById(deletedTodoIdA);
    Map<String, Object> beforeRowB = findSingleTodoRow(accountB.userId());

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}", 999_999_999L)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"변조\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    mockMvc
        .perform(
            patch(PATH + "/{todoId}", deletedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"변조\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    // then
    assertThat(findTodoRowById(deletedTodoIdA)).isEqualTo(beforeDeletedRowA);
    assertThat(findSingleTodoRow(accountB.userId())).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-16-1: 본인 To-do 삭제 시 data 없이 200을 반환하고 soft delete되어 목록·상세·캘린더에서 제외되며 과거 집중 기록·회고·구간·통계와 타 사용자 데이터는 보존된다")
  void deletesOwnTodoSoftlyWhileExcludingCurrentViewsAndPreservingPastFocusRecordsAndStatistics()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    LocalDate todayKst = LocalDate.now(clock.withZone(KST_ZONE));
    LocalDate yesterdayKst = todayKst.minusDays(1);
    LocalDateTime startedAtUtc =
        yesterdayKst
            .atTime(9, 0)
            .atZone(KST_ZONE)
            .withZoneSameInstant(ZoneOffset.UTC)
            .toLocalDateTime();

    long todoIdA =
        createTodoAndGetId(accountA, "삭제 대상 To-do", "전공", "HIGH", todayKst.toString(), 60, null);
    long todoIdAKeep =
        createTodoAndGetId(accountA, "유지되는 A To-do", "전공", "MEDIUM", todayKst.toString(), 40, null);
    long todoIdB =
        createTodoAndGetId(accountB, "B 대조군 To-do", "전공", "LOW", todayKst.toString(), 30, null);

    String sessionId =
        seedCompletedFocusSessionWithReflection(
            accountA.userId(), todoIdA, startedAtUtc, 30, "삭제 전 집중 회고 기록");

    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    Map<String, Object> beforeSessionRow =
        jdbcTemplate.queryForMap(
            "SELECT session_id, users_id, todo_id, status, focus_seconds, break_seconds, "
                + "started_at FROM focus_sessions WHERE session_id = ?",
            sessionId);
    List<Map<String, Object>> beforeIntervals =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionId);
    Map<String, Object> beforeReflectionRow =
        jdbcTemplate.queryForMap(
            "SELECT session_id, note, focus_score FROM focus_reflections WHERE session_id = ?",
            sessionId);

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", todayKst.toString())
                .param("endDate", todayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(2));

    mockMvc
        .perform(
            get("/api/v1/statistics/focus")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("period", "DAY")
                .param("date", yesterdayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.hasRecords").value(true))
        .andExpect(jsonPath("$.data.summary.focusSeconds").value(1800))
        .andExpect(jsonPath("$.data.summary.cumulativeFocusSeconds").value(1800));

    // when
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    Map<String, Object> afterRowA = findTodoRowById(todoIdA);
    assertThat(afterRowA.get("deleted_at")).isNotNull();
    assertThat(afterRowA.get("title")).isEqualTo(beforeRowA.get("title"));
    assertThat(afterRowA.get("name")).isEqualTo(beforeRowA.get("name"));
    assertThat(afterRowA.get("priority")).isEqualTo(beforeRowA.get("priority"));
    assertThat(afterRowA.get("estimated_minutes")).isEqualTo(beforeRowA.get("estimated_minutes"));
    assertThat(toLocalDate(afterRowA.get("due_date")))
        .isEqualTo(toLocalDate(beforeRowA.get("due_date")));

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    MvcResult listResultA =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(1))
            .andReturn();
    assertThat(extractTodoIds(listResultA)).containsExactly(todoIdAKeep);

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", todayKst.toString())
                .param("endDate", todayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdAKeep))
        .andExpect(jsonPath("$.data.todo[0].title").value("유지되는 A To-do"));

    Map<String, Object> afterSessionRow =
        jdbcTemplate.queryForMap(
            "SELECT session_id, users_id, todo_id, status, focus_seconds, break_seconds, "
                + "started_at FROM focus_sessions WHERE session_id = ?",
            sessionId);
    List<Map<String, Object>> afterIntervals =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionId);
    Map<String, Object> afterReflectionRow =
        jdbcTemplate.queryForMap(
            "SELECT session_id, note, focus_score FROM focus_reflections WHERE session_id = ?",
            sessionId);
    assertThat(afterSessionRow).isEqualTo(beforeSessionRow);
    assertThat(afterIntervals).isEqualTo(beforeIntervals);
    assertThat(afterReflectionRow).isEqualTo(beforeReflectionRow);

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("period", "DAY")
                .param("date", yesterdayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.length()").value(1))
        .andExpect(jsonPath("$.data.session[0].sessionId").value(sessionId))
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("삭제 대상 To-do"))
        .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(30))
        .andExpect(jsonPath("$.data.session[0].reflection").value("삭제 전 집중 회고 기록"));

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList/{sessionId}", sessionId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.sessionId").value(sessionId))
        .andExpect(jsonPath("$.data.status").value("COMPLETED"))
        .andExpect(jsonPath("$.data.todoTitle").value("삭제 대상 To-do"))
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(30));

    mockMvc
        .perform(
            get("/api/v1/statistics/focus")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("period", "DAY")
                .param("date", yesterdayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.hasRecords").value(true))
        .andExpect(jsonPath("$.data.summary.focusSeconds").value(1800))
        .andExpect(jsonPath("$.data.summary.cumulativeFocusSeconds").value(1800));

    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
    MvcResult listResultB =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(1))
            .andReturn();
    assertThat(extractTodoIds(listResultB)).containsExactly(todoIdB);
  }

  @Test
  @DisplayName("BE-16-1: 삭제된 본인 To-do는 신규 집중 세션 시작·진행 중 세션 연결·재삭제에서 모두 404 TODO_NOT_FOUND를 반환한다")
  void rejectsLinkingDeletedTodoToNewOrActiveFocusSessionAndSecondDeleteWithNotFound()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoIdA =
        createTodoAndGetId(accountA, "삭제 후 연결 차단 대상", "전공", "HIGH", "2026-12-10", 60, null);
    long todoIdB = createTodoAndGetId(accountB, "B 대조군 To-do", "전공", "LOW", "2026-12-10", 30, null);

    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    Map<String, Object> deletedRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    Map<String, Object> startWithDeletedTodoBody = new HashMap<>();
    startWithDeletedTodoBody.put("focusMinutes", 25);
    startWithDeletedTodoBody.put("breakMinutes", 5);
    startWithDeletedTodoBody.put("repeatCount", 1);
    startWithDeletedTodoBody.put("todoId", todoIdA);

    // when
    mockMvc
        .perform(
            post("/api/v1/focus-sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(startWithDeletedTodoBody)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    Integer sessionCountAfterRejectedStart =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_sessions WHERE users_id = ?",
            Integer.class,
            accountA.userId());
    assertThat(sessionCountAfterRejectedStart).isZero();

    Map<String, Object> startWithoutTodoBody = new HashMap<>();
    startWithoutTodoBody.put("focusMinutes", 25);
    startWithoutTodoBody.put("breakMinutes", 5);
    startWithoutTodoBody.put("repeatCount", 1);

    MvcResult activeStartResult =
        mockMvc
            .perform(
                post("/api/v1/focus-sessions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(startWithoutTodoBody)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andReturn();
    String activeSessionId =
        objectMapper
            .readTree(activeStartResult.getResponse().getContentAsString())
            .path("data")
            .path("sessionId")
            .asText();
    assertThat(activeSessionId).isNotBlank();

    mockMvc
        .perform(
            patch("/api/v1/focus-sessions/{sessionId}/todo", activeSessionId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("todoId", todoIdA))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    // then
    Long linkedTodoId =
        jdbcTemplate.queryForObject(
            "SELECT todo_id FROM focus_sessions WHERE session_id = ?", Long.class, activeSessionId);
    assertThat(linkedTodoId).isNull();
    assertThat(findTodoRowById(todoIdA)).isEqualTo(deletedRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-16-2: 타 사용자 To-do 삭제 요청 시 403 TODO_DELETE_FORBIDDEN을 반환하고 deleted_at·알림·연결 세션·집중 통계·본인 데이터는 변경하지 않는다")
  void rejectsDeletingOtherUsersTodoAndPreservesTargetTodoFocusRecordsAndStatistics()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    LocalDate todayKst = LocalDate.now(clock.withZone(KST_ZONE));
    LocalDate yesterdayKst = todayKst.minusDays(1);
    LocalDateTime startedAtUtc =
        yesterdayKst
            .atTime(9, 0)
            .atZone(KST_ZONE)
            .withZoneSameInstant(ZoneOffset.UTC)
            .toLocalDateTime();
    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long todoIdA =
        createTodoAndGetId(accountA, "A 대조군 To-do", "전공", "MEDIUM", todayKst.toString(), 40, null);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 보호 대상 To-do", "전공", "HIGH", todayKst.toString(), 60, futureReminderAt);
    String sessionIdB =
        seedCompletedFocusSessionWithReflection(
            accountB.userId(), todoIdB, startedAtUtc, 30, "B 집중 회고 원본");

    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    assertThat(beforeRowB.get("deleted_at")).isNull();
    assertThat(beforeRowB.get("reminder_at")).isNotNull();
    assertThat(beforeRowB.get("reminder_activated_at")).isNotNull();

    Map<String, Object> beforeSessionRowB =
        jdbcTemplate.queryForMap(
            "SELECT session_id, users_id, todo_id, status, focus_seconds, break_seconds, "
                + "started_at FROM focus_sessions WHERE session_id = ?",
            sessionIdB);
    List<Map<String, Object>> beforeIntervalsB =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdB);
    Map<String, Object> beforeReflectionRowB =
        jdbcTemplate.queryForMap(
            "SELECT session_id, note, focus_score FROM focus_reflections WHERE session_id = ?",
            sessionIdB);

    // when
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_DELETE_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    Map<String, Object> afterRowB = findTodoRowById(todoIdB);
    assertThat(afterRowB).isEqualTo(beforeRowB);
    assertThat(afterRowB.get("deleted_at")).isNull();
    assertThat(findTodoRowById(todoIdA)).isEqualTo(beforeRowA);

    Map<String, Object> afterSessionRowB =
        jdbcTemplate.queryForMap(
            "SELECT session_id, users_id, todo_id, status, focus_seconds, break_seconds, "
                + "started_at FROM focus_sessions WHERE session_id = ?",
            sessionIdB);
    List<Map<String, Object>> afterIntervalsB =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdB);
    Map<String, Object> afterReflectionRowB =
        jdbcTemplate.queryForMap(
            "SELECT session_id, note, focus_score FROM focus_reflections WHERE session_id = ?",
            sessionIdB);
    assertThat(afterSessionRowB).isEqualTo(beforeSessionRowB);
    assertThat(afterIntervalsB).isEqualTo(beforeIntervalsB);
    assertThat(afterReflectionRowB).isEqualTo(beforeReflectionRowB);

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("B 보호 대상 To-do"))
        .andExpect(jsonPath("$.data.reminderAt").isNotEmpty());

    MvcResult listResultB =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(1))
            .andReturn();
    assertThat(extractTodoIds(listResultB)).containsExactly(todoIdB);

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .param("period", "DAY")
                .param("date", yesterdayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.length()").value(1))
        .andExpect(jsonPath("$.data.session[0].sessionId").value(sessionIdB))
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("B 보호 대상 To-do"))
        .andExpect(jsonPath("$.data.session[0].totalFocusMinutes").value(30))
        .andExpect(jsonPath("$.data.session[0].reflection").value("B 집중 회고 원본"));

    mockMvc
        .perform(
            get("/api/v1/statistics/focus")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .param("period", "DAY")
                .param("date", yesterdayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.hasRecords").value(true))
        .andExpect(jsonPath("$.data.summary.focusSeconds").value(1800))
        .andExpect(jsonPath("$.data.summary.cumulativeFocusSeconds").value(1800));
  }

  @Test
  @DisplayName("BE-16-2: 존재하지 않거나 이미 삭제된 타 사용자 To-do 삭제 요청 시 404 TODO_NOT_FOUND를 반환하고 정상 데이터는 유지한다")
  void returnsNotFoundWhenDeletingNonExistentOrAlreadyDeletedOtherUsersTodo() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountB, "전공");

    long activeTodoIdB =
        createTodoAndGetId(accountB, "B 활성 To-do", "전공", "HIGH", "2026-12-10", 60, null);
    long deletedTodoIdB =
        createTodoAndGetId(accountB, "B 기삭제 To-do", "전공", "LOW", "2026-12-10", 30, null);
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", deletedTodoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk());

    Map<String, Object> beforeActiveRowB = findTodoRowById(activeTodoIdB);
    Map<String, Object> beforeDeletedRowB = findTodoRowById(deletedTodoIdB);

    // when
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", 999_999_999L)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    mockMvc
        .perform(
            delete(PATH + "/{todoId}", deletedTodoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    // then
    assertThat(findTodoRowById(activeTodoIdB)).isEqualTo(beforeActiveRowB);
    assertThat(findTodoRowById(deletedTodoIdB)).isEqualTo(beforeDeletedRowB);
  }

  @Test
  @DisplayName(
      "BE-17-1: 본인 미완료 To-do를 완료(true) 전환 시 200을 반환하고 completed_at·updated_at·상세·목록·캘린더를 동기화하며 동일 상태 재요청 시 409 TODO_STATE_CONFLICT를 반환하고 집중 구간은 유지한다")
  void completesOwnTodoAndRejectsDuplicateTrue() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    LocalDate todayKst = LocalDate.now(clock.withZone(KST_ZONE));
    LocalDate yesterdayKst = todayKst.minusDays(1);
    LocalDateTime startedAtUtc =
        yesterdayKst
            .atTime(9, 0)
            .atZone(KST_ZONE)
            .withZoneSameInstant(ZoneOffset.UTC)
            .toLocalDateTime();
    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long todoIdA =
        createTodoAndGetId(
            accountA, "완료 전환 대상 To-do", "전공", "HIGH", todayKst.toString(), 60, futureReminderAt);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 대조군 To-do", "전공", "LOW", todayKst.toString(), 30, futureReminderAt);
    String sessionIdA =
        seedCompletedFocusSessionWithReflection(
            accountA.userId(), todoIdA, startedAtUtc, 30, "완료 전환 전 집중 회고");

    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    LocalDateTime beforeUpdatedAtA = toLocalDateTime(beforeRowA.get("updated_at"));
    assertThat(beforeRowA.get("completed_at")).isNull();
    assertThat(beforeRowA.get("reminder_activated_at")).isNotNull();
    List<Map<String, Object>> beforeIntervalsA =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdA);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", true))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    Map<String, Object> completedRowA = findTodoRowById(todoIdA);
    assertThat(completedRowA.get("completed_at")).isNotNull();
    assertThat(toLocalDateTime(completedRowA.get("updated_at"))).isAfter(beforeUpdatedAtA);
    assertThat(completedRowA.get("reminder_activated_at")).isNull();

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completed").value(true));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].completed").value(true));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", todayKst.toString())
                .param("endDate", todayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].isCompleted").value(true));

    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", true))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_STATE_CONFLICT"));

    assertThat(findTodoRowById(todoIdA)).isEqualTo(completedRowA);
    List<Map<String, Object>> afterIntervalsA =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdA);
    assertThat(afterIntervalsA).isEqualTo(beforeIntervalsA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-17-1: 별도 fixture에서 완료된 To-do를 미완료(false) 전환 시 completed_at을 null로 초기화하고 updated_at을 갱신하며 상세·목록·캘린더 일치 및 동일 상태 재요청 409와 집중 구간 보존을 검증한다")
  void revertsCompletedTodoAndRejectsDuplicateFalse() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    LocalDate todayKst = LocalDate.now(clock.withZone(KST_ZONE));
    LocalDate yesterdayKst = todayKst.minusDays(1);
    LocalDateTime startedAtUtc =
        yesterdayKst
            .atTime(9, 0)
            .atZone(KST_ZONE)
            .withZoneSameInstant(ZoneOffset.UTC)
            .toLocalDateTime();
    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long todoIdA =
        createTodoAndGetId(
            accountA, "미완료 복원 대상 To-do", "전공", "HIGH", todayKst.toString(), 60, futureReminderAt);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 대조군 To-do", "전공", "LOW", todayKst.toString(), 30, futureReminderAt);
    String sessionIdA =
        seedCompletedFocusSessionWithReflection(
            accountA.userId(), todoIdA, startedAtUtc, 25, "미완료 전환 전 집중 회고");
    updateTodoCompletion(accountA, todoIdA, true);

    Map<String, Object> beforeCompletedRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    LocalDateTime beforeUpdatedAtA = toLocalDateTime(beforeCompletedRowA.get("updated_at"));
    assertThat(beforeCompletedRowA.get("completed_at")).isNotNull();
    List<Map<String, Object>> beforeIntervalsA =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdA);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", false))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    Map<String, Object> revertedRowA = findTodoRowById(todoIdA);
    assertThat(revertedRowA.get("completed_at")).isNull();
    assertThat(toLocalDateTime(revertedRowA.get("updated_at"))).isAfter(beforeUpdatedAtA);
    assertThat(revertedRowA.get("reminder_activated_at")).isNotNull();

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completed").value(false));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].completed").value(false));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", todayKst.toString())
                .param("endDate", todayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].isCompleted").value(false));

    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", false))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_STATE_CONFLICT"));

    assertThat(findTodoRowById(todoIdA)).isEqualTo(revertedRowA);
    List<Map<String, Object>> afterIntervalsA =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdA);
    assertThat(afterIntervalsA).isEqualTo(beforeIntervalsA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-17-2: 미완료 To-do에 완료(true) 순차 재전송 시 최초 200·재요청 409 TODO_STATE_CONFLICT를 반환하고 DB·알림·목록·집중 기록 정합성을 유지한다")
  void rejectsSequentialDuplicateTrueCompletionAndPreservesConsistency() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();
    long todoIdA =
        createTodoAndGetId(
            accountA, "순차 완료 중복 테스트", "전공", "HIGH", "2026-12-10", 60, futureReminderAt);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 대조군 To-do", "전공", "LOW", "2026-12-10", 30, futureReminderAt);

    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    LocalDateTime beforeUpdatedAtA = toLocalDateTime(beforeRowA.get("updated_at"));

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", true))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    Map<String, Object> completedRowA = findTodoRowById(todoIdA);

    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", true))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("TODO_STATE_CONFLICT"));

    // then
    Map<String, Object> finalRowA = findTodoRowById(todoIdA);
    assertThat(finalRowA).isEqualTo(completedRowA);
    assertThat(finalRowA.get("completed_at")).isNotNull();
    assertThat(toLocalDateTime(finalRowA.get("updated_at"))).isAfter(beforeUpdatedAtA);
    assertThat(finalRowA.get("reminder_activated_at")).isNull();

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].completed").value(true));

    Integer focusSessionCountA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_sessions WHERE users_id = ?",
            Integer.class,
            accountA.userId());
    assertThat(focusSessionCountA).isZero();
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-17-2: 미완료 To-do에 완료(true) 동시 요청 시 배리어 경합에서 1회만 200 성공하고 나머지는 409 TODO_STATE_CONFLICT를 반환하며 최종 DB·알림·목록이 일치한다")
  void allowsSingleSuccessOnConcurrentTrueCompletionRequests() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();
    long todoIdA =
        createTodoAndGetId(
            accountA, "동시 true 경합 대상", "전공", "HIGH", "2026-12-10", 60, futureReminderAt);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 대조군 To-do", "전공", "LOW", "2026-12-10", 30, futureReminderAt);

    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    LocalDateTime beforeUpdatedAtA = toLocalDateTime(beforeRowA.get("updated_at"));

    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch readyLatch = new CountDownLatch(2);
    CountDownLatch startLatch = new CountDownLatch(1);

    // when
    List<MvcResult> results = new ArrayList<>();
    try {
      Future<MvcResult> firstFuture =
          executor.submit(
              () -> performConcurrentCompletion(accountA, todoIdA, true, readyLatch, startLatch));
      Future<MvcResult> secondFuture =
          executor.submit(
              () -> performConcurrentCompletion(accountA, todoIdA, true, readyLatch, startLatch));
      assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
      startLatch.countDown();
      results.add(firstFuture.get(15, TimeUnit.SECONDS));
      results.add(secondFuture.get(15, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
    }

    // then
    List<Integer> statuses = results.stream().map(r -> r.getResponse().getStatus()).toList();
    assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    for (MvcResult result : results) {
      JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
      if (result.getResponse().getStatus() == 200) {
        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.has("data")).isFalse();
      } else {
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("error").path("code").asText()).isEqualTo("TODO_STATE_CONFLICT");
      }
    }

    Map<String, Object> finalRowA = findTodoRowById(todoIdA);
    assertThat(finalRowA.get("completed_at")).isNotNull();
    assertThat(toLocalDateTime(finalRowA.get("updated_at"))).isAfter(beforeUpdatedAtA);
    assertThat(finalRowA.get("reminder_activated_at")).isNull();

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdA))
        .andExpect(jsonPath("$.data.todo[0].completed").value(true));

    Integer focusSessionCountA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_sessions WHERE users_id = ?",
            Integer.class,
            accountA.userId());
    assertThat(focusSessionCountA).isZero();
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-17-2: 미완료 To-do에 true·false 동시 요청 및 완료 해제 경합 시 일관된 최종 DB·알림·목록 상태를 유지하고 완료 해제 시 completed_at=null과 중복 집중 기록 미생성을 보장한다")
  void handlesConcurrentTrueFalseAndUncompleteConsistently() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();
    long todoIdRace =
        createTodoAndGetId(
            accountA, "true-false 동시 경합 대상", "전공", "HIGH", "2026-12-10", 60, futureReminderAt);
    long todoIdUncomplete =
        createTodoAndGetId(
            accountA, "완료 해제 동시 경합 대상", "전공", "MEDIUM", "2026-12-10", 45, futureReminderAt);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 대조군 To-do", "전공", "LOW", "2026-12-10", 30, futureReminderAt);

    updateTodoCompletion(accountA, todoIdUncomplete, true);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch raceReady = new CountDownLatch(2);
    CountDownLatch raceStart = new CountDownLatch(1);
    CountDownLatch uncompleteReady = new CountDownLatch(2);
    CountDownLatch uncompleteStart = new CountDownLatch(1);

    // when
    MvcResult trueResult;
    MvcResult falseResult;
    List<MvcResult> uncompleteResults = new ArrayList<>();
    try {
      Future<MvcResult> trueFuture =
          executor.submit(
              () -> performConcurrentCompletion(accountA, todoIdRace, true, raceReady, raceStart));
      Future<MvcResult> falseFuture =
          executor.submit(
              () -> performConcurrentCompletion(accountA, todoIdRace, false, raceReady, raceStart));
      assertThat(raceReady.await(5, TimeUnit.SECONDS)).isTrue();
      raceStart.countDown();
      trueResult = trueFuture.get(15, TimeUnit.SECONDS);
      falseResult = falseFuture.get(15, TimeUnit.SECONDS);

      Future<MvcResult> firstUncomplete =
          executor.submit(
              () ->
                  performConcurrentCompletion(
                      accountA, todoIdUncomplete, false, uncompleteReady, uncompleteStart));
      Future<MvcResult> secondUncomplete =
          executor.submit(
              () ->
                  performConcurrentCompletion(
                      accountA, todoIdUncomplete, false, uncompleteReady, uncompleteStart));
      assertThat(uncompleteReady.await(5, TimeUnit.SECONDS)).isTrue();
      uncompleteStart.countDown();
      uncompleteResults.add(firstUncomplete.get(15, TimeUnit.SECONDS));
      uncompleteResults.add(secondUncomplete.get(15, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
    }

    // then
    assertThat(trueResult.getResponse().getStatus()).isEqualTo(200);
    int falseStatus = falseResult.getResponse().getStatus();
    assertThat(falseStatus).isIn(200, 409);
    Map<String, Object> finalRaceRow = findTodoRowById(todoIdRace);
    if (falseStatus == 200) {
      assertThat(finalRaceRow.get("completed_at")).isNull();
      assertThat(finalRaceRow.get("reminder_activated_at")).isNotNull();
      mockMvc
          .perform(
              get(PATH + "/{todoId}", todoIdRace)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.completed").value(false));
    } else {
      JsonNode falseBody = objectMapper.readTree(falseResult.getResponse().getContentAsString());
      assertThat(falseBody.path("error").path("code").asText()).isEqualTo("TODO_STATE_CONFLICT");
      assertThat(finalRaceRow.get("completed_at")).isNotNull();
      assertThat(finalRaceRow.get("reminder_activated_at")).isNull();
      mockMvc
          .perform(
              get(PATH + "/{todoId}", todoIdRace)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.completed").value(true));
    }

    List<Integer> uncompleteStatuses =
        uncompleteResults.stream().map(r -> r.getResponse().getStatus()).toList();
    assertThat(uncompleteStatuses).containsExactlyInAnyOrder(200, 409);
    for (MvcResult result : uncompleteResults) {
      if (result.getResponse().getStatus() == 409) {
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("error").path("code").asText()).isEqualTo("TODO_STATE_CONFLICT");
      }
    }

    Map<String, Object> finalUncompleteRow = findTodoRowById(todoIdUncomplete);
    assertThat(finalUncompleteRow.get("completed_at")).isNull();
    assertThat(finalUncompleteRow.get("reminder_activated_at")).isNotNull();
    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdUncomplete)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completed").value(false));

    Integer focusSessionCountA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM focus_sessions WHERE users_id = ?",
            Integer.class,
            accountA.userId());
    assertThat(focusSessionCountA).isZero();
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-18-1: 캘린더 기간 조회 시 startDate~endDate 경계 포함 본인 미삭제 To-do만 dueDate ASC→createdAt DESC→priority→id DESC 순으로 반환하고 경계 밖·타인·삭제 데이터는 제외한다")
  void returnsCalendarTodosInRangeSortedAndExcludesOutOfRangeDeletedAndOtherUsers()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoOutBefore =
        createTodoAndGetId(accountA, "경계 이전 11/30", "전공", "HIGH", "2026-11-30", 30, null);
    long todoDec01 =
        createTodoAndGetId(accountA, "12월 1일 완료 과제", "전공", "MEDIUM", "2026-12-01", 60, null);
    updateTodoCompletion(accountA, todoDec01, true);

    long todoDec15SameTimeHighFirst =
        createTodoAndGetId(accountA, "12월 15일 HIGH 선행", "전공", "HIGH", "2026-12-15", 45, null);
    long todoDec15SameTimeHighSecond =
        createTodoAndGetId(accountA, "12월 15일 HIGH 후행", "전공", "HIGH", "2026-12-15", 45, null);
    long todoDec15SameTimeLow =
        createTodoAndGetId(accountA, "12월 15일 LOW 동일시각", "전공", "LOW", "2026-12-15", 45, null);
    long todoDec15Newer =
        createTodoAndGetId(accountA, "12월 15일 최신 생성", "전공", "LOW", "2026-12-15", 20, null);
    long todoDec15Deleted =
        createTodoAndGetId(accountA, "12월 15일 삭제됨", "전공", "HIGH", "2026-12-15", 30, null);
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todoDec15Deleted)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    LocalDateTime sameCreatedAt = LocalDateTime.of(2026, 12, 1, 10, 0, 0);
    LocalDateTime newerCreatedAt = LocalDateTime.of(2026, 12, 1, 12, 0, 0);
    jdbcTemplate.update(
        "UPDATE todos SET created_at = ? WHERE todo_id IN (?, ?, ?)",
        sameCreatedAt,
        todoDec15SameTimeHighFirst,
        todoDec15SameTimeHighSecond,
        todoDec15SameTimeLow);
    jdbcTemplate.update(
        "UPDATE todos SET created_at = ? WHERE todo_id = ?", newerCreatedAt, todoDec15Newer);

    long todoDec31 =
        createTodoAndGetId(accountA, "12월 31일 마감 과제", "전공", "LOW", "2026-12-31", 50, null);
    long todoOutAfter =
        createTodoAndGetId(accountA, "경계 이후 1/1", "전공", "HIGH", "2027-01-01", 30, null);
    long todoBDec15 =
        createTodoAndGetId(accountB, "B 12월 15일 과제", "전공", "HIGH", "2026-12-15", 60, null);

    Map<String, Object> beforeRowB = findTodoRowById(todoBDec15);

    // when
    MvcResult resultA =
        mockMvc
            .perform(
                get("/api/v1/calendar")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("startDate", "2026-12-01")
                    .param("endDate", "2026-12-31"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andExpect(jsonPath("$.data.todo.length()").value(6))
            .andExpect(jsonPath("$.data.todo[0].todoId").value(todoDec01))
            .andExpect(jsonPath("$.data.todo[0].date").value("2026-12-01"))
            .andExpect(jsonPath("$.data.todo[0].title").value("12월 1일 완료 과제"))
            .andExpect(jsonPath("$.data.todo[0].isCompleted").value(true))
            .andExpect(jsonPath("$.data.todo[1].todoId").value(todoDec15Newer))
            .andExpect(jsonPath("$.data.todo[1].date").value("2026-12-15"))
            .andExpect(jsonPath("$.data.todo[1].title").value("12월 15일 최신 생성"))
            .andExpect(jsonPath("$.data.todo[1].isCompleted").value(false))
            .andExpect(jsonPath("$.data.todo[2].todoId").value(todoDec15SameTimeHighSecond))
            .andExpect(jsonPath("$.data.todo[2].date").value("2026-12-15"))
            .andExpect(jsonPath("$.data.todo[2].title").value("12월 15일 HIGH 후행"))
            .andExpect(jsonPath("$.data.todo[2].isCompleted").value(false))
            .andExpect(jsonPath("$.data.todo[3].todoId").value(todoDec15SameTimeHighFirst))
            .andExpect(jsonPath("$.data.todo[3].date").value("2026-12-15"))
            .andExpect(jsonPath("$.data.todo[3].title").value("12월 15일 HIGH 선행"))
            .andExpect(jsonPath("$.data.todo[3].isCompleted").value(false))
            .andExpect(jsonPath("$.data.todo[4].todoId").value(todoDec15SameTimeLow))
            .andExpect(jsonPath("$.data.todo[4].date").value("2026-12-15"))
            .andExpect(jsonPath("$.data.todo[4].title").value("12월 15일 LOW 동일시각"))
            .andExpect(jsonPath("$.data.todo[4].isCompleted").value(false))
            .andExpect(jsonPath("$.data.todo[5].todoId").value(todoDec31))
            .andExpect(jsonPath("$.data.todo[5].date").value("2026-12-31"))
            .andExpect(jsonPath("$.data.todo[5].title").value("12월 31일 마감 과제"))
            .andExpect(jsonPath("$.data.todo[5].isCompleted").value(false))
            .andReturn();

    // then
    List<Long> returnedIdsA = extractTodoIds(resultA);
    assertThat(returnedIdsA)
        .containsExactly(
            todoDec01,
            todoDec15Newer,
            todoDec15SameTimeHighSecond,
            todoDec15SameTimeHighFirst,
            todoDec15SameTimeLow,
            todoDec31)
        .doesNotContain(todoOutBefore, todoOutAfter, todoDec15Deleted, todoBDec15);

    JsonNode todoNodesA =
        objectMapper.readTree(resultA.getResponse().getContentAsString()).path("data").path("todo");
    for (JsonNode item : todoNodesA) {
      Map<String, Object> dbRow = findTodoRowById(item.path("todoId").asLong());
      assertThat(item.path("date").asText())
          .isEqualTo(toLocalDate(dbRow.get("due_date")).toString());
      assertThat(item.path("title").asText()).isEqualTo(dbRow.get("title"));
      assertThat(item.path("isCompleted").asBoolean()).isEqualTo(dbRow.get("completed_at") != null);
    }

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .param("startDate", "2026-12-01")
                .param("endDate", "2026-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoBDec15))
        .andExpect(jsonPath("$.data.todo[0].date").value("2026-12-15"))
        .andExpect(jsonPath("$.data.todo[0].title").value("B 12월 15일 과제"))
        .andExpect(jsonPath("$.data.todo[0].isCompleted").value(false));
    assertThat(findTodoRowById(todoBDec15)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-18-1: 캘린더 조회에서 startDate·endDate 누락 또는 역전 기간 요청 시 400 INVALID_REQUEST를 반환하고 데이터를 유지한다")
  void rejectsCalendarQueryWhenDatesMissingOrReversed() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoIdA = createTodoAndGetId(accountA, "A 캘린더 원본", "전공", "HIGH", "2026-12-15", 60, null);
    long todoIdB = createTodoAndGetId(accountB, "B 캘린더 대조군", "전공", "LOW", "2026-12-15", 30, null);
    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    // when
    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("endDate", "2026-12-31"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", "2026-12-01"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", "2026-12-31")
                .param("endDate", "2026-12-01"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    // then
    assertThat(findTodoRowById(todoIdA)).isEqualTo(beforeRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-18-2: 윤일(2028-02-29)·월말·연말 경계·단일 날짜(start=end)·장기 기간 조회 시 양 끝 포함 200과 정확한 목록을 반환하고 타 사용자 데이터는 제외한다")
  void returnsCalendarTodosForLeapDayMonthYearBoundariesSingleDayAndWideRange() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoYearEnd =
        createTodoAndGetId(accountA, "연말 마감 과제", "전공", "HIGH", "2026-12-31", 40, null);
    long todoNewYear =
        createTodoAndGetId(accountA, "새해 첫날 과제", "전공", "MEDIUM", "2027-01-01", 30, null);
    long todoFeb28 =
        createTodoAndGetId(accountA, "윤년 2월 28일 과제", "전공", "LOW", "2028-02-28", 25, null);
    long todoLeapDay =
        createTodoAndGetId(accountA, "윤일 2월 29일 과제", "전공", "HIGH", "2028-02-29", 60, null);
    long todoMar01 =
        createTodoAndGetId(accountA, "3월 1일 경계 과제", "전공", "MEDIUM", "2028-03-01", 35, null);
    long todoBLeapDay =
        createTodoAndGetId(accountB, "B 윤일 대조군 과제", "전공", "HIGH", "2028-02-29", 50, null);
    Map<String, Object> beforeRowB = findTodoRowById(todoBLeapDay);

    // when
    MvcResult singleDayResult =
        mockMvc
            .perform(
                get("/api/v1/calendar")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("startDate", "2028-02-29")
                    .param("endDate", "2028-02-29"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.todo.length()").value(1))
            .andExpect(jsonPath("$.data.todo[0].todoId").value(todoLeapDay))
            .andExpect(jsonPath("$.data.todo[0].date").value("2028-02-29"))
            .andExpect(jsonPath("$.data.todo[0].title").value("윤일 2월 29일 과제"))
            .andReturn();

    MvcResult monthBoundaryResult =
        mockMvc
            .perform(
                get("/api/v1/calendar")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("startDate", "2028-02-28")
                    .param("endDate", "2028-03-01"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(3))
            .andReturn();

    MvcResult yearBoundaryResult =
        mockMvc
            .perform(
                get("/api/v1/calendar")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("startDate", "2026-12-31")
                    .param("endDate", "2027-01-01"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(2))
            .andReturn();

    MvcResult wideRangeResult =
        mockMvc
            .perform(
                get("/api/v1/calendar")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("startDate", "2020-01-01")
                    .param("endDate", "2035-12-31"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.todo.length()").value(5))
            .andReturn();

    // then
    assertThat(extractTodoIds(singleDayResult))
        .containsExactly(todoLeapDay)
        .doesNotContain(todoBLeapDay);
    assertThat(extractTodoIds(monthBoundaryResult))
        .containsExactly(todoFeb28, todoLeapDay, todoMar01)
        .doesNotContain(todoBLeapDay);
    assertThat(extractTodoIds(yearBoundaryResult)).containsExactly(todoYearEnd, todoNewYear);
    assertThat(extractTodoIds(wideRangeResult))
        .containsExactly(todoYearEnd, todoNewYear, todoFeb28, todoLeapDay, todoMar01)
        .doesNotContain(todoBLeapDay);
    assertThat(findTodoRowById(todoBLeapDay)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName("BE-18-2: 데이터가 없는 단일 날짜 및 빈 기간 캘린더 조회 시 200과 빈 todo 배열을 반환하며 타 사용자 데이터는 노출하지 않는다")
  void returnsEmptyCalendarArrayForEmptyDatesWithoutExposingOtherUsersTodos() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoIdA =
        createTodoAndGetId(accountA, "A 다른 달 과제", "전공", "MEDIUM", "2026-12-10", 30, null);
    long todoIdB =
        createTodoAndGetId(accountB, "B 6월 15일 과제", "전공", "HIGH", "2028-06-15", 60, null);
    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    // when
    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", "2028-06-15")
                .param("endDate", "2028-06-15"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.todo").isArray())
        .andExpect(jsonPath("$.data.todo.length()").value(0));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", "2028-06-01")
                .param("endDate", "2028-06-30"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.todo").isArray())
        .andExpect(jsonPath("$.data.todo.length()").value(0));

    // then
    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .param("startDate", "2028-06-15")
                .param("endDate", "2028-06-15"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(1))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(todoIdB));
    assertThat(findTodoRowById(todoIdA)).isEqualTo(beforeRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-18-2: 비윤년 2/29·잘못된 날짜 형식·빈 문자열·파라미터 누락·start>end 캘린더 요청 시 모두 400 INVALID_REQUEST를 반환하고 데이터를 유지한다")
  void rejectsInvalidCalendarDateFormatsMissingParamsAndReversedRange() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoIdA = createTodoAndGetId(accountA, "A 보호 과제", "전공", "HIGH", "2028-02-29", 60, null);
    long todoIdB = createTodoAndGetId(accountB, "B 보호 과제", "전공", "LOW", "2028-02-29", 30, null);
    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    List<String[]> invalidPairs =
        List.of(
            new String[] {"2027-02-29", "2027-03-01"},
            new String[] {"2026-12-01", "2026-13-01"},
            new String[] {"2026/12/01", "2026-12-31"},
            new String[] {"not-a-date", "2026-12-31"},
            new String[] {"", "2026-12-31"},
            new String[] {"2028-03-01", "2028-02-29"});

    // when
    for (String[] pair : invalidPairs) {
      mockMvc
          .perform(
              get("/api/v1/calendar")
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .param("startDate", pair[0])
                  .param("endDate", pair[1]))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("startDate", "2028-02-01"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    mockMvc
        .perform(
            get("/api/v1/calendar")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("endDate", "2028-02-29"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

    // then
    assertThat(findTodoRowById(todoIdA)).isEqualTo(beforeRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-35: 부분 수정 시 생략 필드는 유지하고 reminderAt 변경·null 해제를 반영하며 타 필드 null 및 빈 PATCH는 400 INVALID_REQUEST로 거부한다")
  void updatesAndClearsReminderOnPartialPatchAndRejectsOtherNullsOrEmptyPatch() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    Instant firstFuture = clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    Instant secondFuture =
        clock.instant().plus(4, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    String firstReminderAt = OffsetDateTime.ofInstant(firstFuture, KST_ZONE).toString();
    String secondReminderAt = OffsetDateTime.ofInstant(secondFuture, KST_ZONE).toString();
    LocalDateTime expectedSecondUtc = LocalDateTime.ofInstant(secondFuture, ZoneOffset.UTC);

    long todoIdA =
        createTodoAndGetId(accountA, "예약 수정 원본", "전공", "HIGH", "2026-12-10", 60, firstReminderAt);
    long todoIdB =
        createTodoAndGetId(accountB, "B 대조군 원본", "전공", "LOW", "2026-12-10", 30, firstReminderAt);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reminderAt", secondReminderAt))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    Map<String, Object> rescheduledRowA = findTodoRowById(todoIdA);
    assertThat(rescheduledRowA.get("title")).isEqualTo("예약 수정 원본");
    assertThat(rescheduledRowA.get("name")).isEqualTo("전공");
    assertThat(rescheduledRowA.get("priority")).isEqualTo("HIGH");
    assertThat(toLocalDate(rescheduledRowA.get("due_date"))).isEqualTo(LocalDate.of(2026, 12, 10));
    assertThat(((Number) rescheduledRowA.get("estimated_minutes")).intValue()).isEqualTo(60);
    assertThat(toLocalDateTime(rescheduledRowA.get("reminder_at"))).isEqualTo(expectedSecondUtc);
    assertThat(rescheduledRowA.get("reminder_activated_at")).isNotNull();

    mockMvc
        .perform(
            patch(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reminderAt\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    Map<String, Object> clearedRowA = findTodoRowById(todoIdA);
    assertThat(clearedRowA.get("reminder_at")).isNull();
    assertThat(clearedRowA.get("reminder_activated_at")).isNull();
    assertThat(clearedRowA.get("title")).isEqualTo("예약 수정 원본");

    List<String> invalidBodies =
        List.of(
            "{}",
            "{\"title\":null}",
            "{\"name\":null}",
            "{\"priority\":null}",
            "{\"dueDate\":null}",
            "{\"estimatedMinutes\":null}");
    for (String invalidBody : invalidBodies) {
      mockMvc
          .perform(
              patch(PATH + "/{todoId}", todoIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(invalidBody))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(findTodoRowById(todoIdA)).isEqualTo(clearedRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-35: 종료 세션 연결 완료 To-do의 제목 수정·완료 재요청 409·완료 해제·Soft Delete 후 과거 집중 기록·보존 제목 유지와 신규 연결 404를 검증한다")
  void preservesPastFocusHistoryAcrossCompletedTodoTitleUpdateCompletionToggleAndSoftDelete()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    LocalDate todayKst = LocalDate.now(clock.withZone(KST_ZONE));
    LocalDate yesterdayKst = todayKst.minusDays(1);
    LocalDateTime startedAtUtc =
        yesterdayKst
            .atTime(9, 0)
            .atZone(KST_ZONE)
            .withZoneSameInstant(ZoneOffset.UTC)
            .toLocalDateTime();
    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long todoIdA =
        createTodoAndGetId(
            accountA, "최초 완료 과제 제목", "전공", "HIGH", todayKst.toString(), 60, futureReminderAt);
    long todoIdB =
        createTodoAndGetId(
            accountB, "B 대조군 과제", "전공", "LOW", todayKst.toString(), 30, futureReminderAt);
    String sessionIdA =
        seedCompletedFocusSessionWithReflection(
            accountA.userId(), todoIdA, startedAtUtc, 30, "EDGE-35 집중 회고");
    updateTodoCompletion(accountA, todoIdA, true);

    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);
    List<Map<String, Object>> beforeIntervalsA =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdA);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", true))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("TODO_STATE_CONFLICT"));

    mockMvc
        .perform(
            patch(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("title", "수정 후 보존 제목"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList/{sessionId}", sessionIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todoTitle").value("수정 후 보존 제목"))
        .andExpect(jsonPath("$.data.totalFocusMinutes").value(30));

    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", false))))
        .andExpect(status().isOk());
    Map<String, Object> uncompletedRowA = findTodoRowById(todoIdA);
    assertThat(uncompletedRowA.get("completed_at")).isNull();
    assertThat(uncompletedRowA.get("reminder_activated_at")).isNotNull();

    mockMvc
        .perform(
            delete(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    // then
    Map<String, Object> deletedRowA = findTodoRowById(todoIdA);
    assertThat(deletedRowA.get("deleted_at")).isNotNull();
    assertThat(deletedRowA.get("title")).isEqualTo("수정 후 보존 제목");

    mockMvc
        .perform(
            get(PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    Map<String, Object> newSessionWithDeletedTodo = new HashMap<>();
    newSessionWithDeletedTodo.put("focusMinutes", 25);
    newSessionWithDeletedTodo.put("breakMinutes", 5);
    newSessionWithDeletedTodo.put("repeatCount", 1);
    newSessionWithDeletedTodo.put("todoId", todoIdA);
    mockMvc
        .perform(
            post("/api/v1/focus-sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(newSessionWithDeletedTodo)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("TODO_NOT_FOUND"));

    mockMvc
        .perform(
            get("/api/v1/focus-sessions/sessionList")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("period", "DAY")
                .param("date", yesterdayKst.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.session.length()").value(1))
        .andExpect(jsonPath("$.data.session[0].sessionId").value(sessionIdA))
        .andExpect(jsonPath("$.data.session[0].todoTitle").value("수정 후 보존 제목"))
        .andExpect(jsonPath("$.data.session[0].reflection").value("EDGE-35 집중 회고"));

    List<Map<String, Object>> afterIntervalsA =
        jdbcTemplate.queryForList(
            "SELECT i.kind, i.started_at, i.ended_at FROM focus_intervals i "
                + "JOIN focus_rounds r ON i.round_id = r.round_id WHERE r.session_id = ?",
            sessionIdA);
    assertThat(afterIntervalsA).isEqualTo(beforeIntervalsA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-35: 카테고리 rename·delete 시 본인의 미삭제 To-do name만 변경·빈 문자열 초기화되고 삭제된 To-do와 타 사용자 To-do는 유지된다")
  void propagatesCategoryRenameAndDeleteOnlyToOwnNonDeletedTodos() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    Long categoryIdA =
        jdbcTemplate.queryForObject(
            "SELECT category_id FROM category WHERE users_id = ? AND name = ?",
            Long.class,
            accountA.userId(),
            "전공");
    assertThat(categoryIdA).isNotNull();

    long activeTodoIdA =
        createTodoAndGetId(accountA, "A 활성 To-do", "전공", "HIGH", "2026-12-10", 60, null);
    long deletedTodoIdA =
        createTodoAndGetId(accountA, "A 삭제 To-do", "전공", "MEDIUM", "2026-12-10", 30, null);
    mockMvc
        .perform(
            delete(PATH + "/{todoId}", deletedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());
    long activeTodoIdB =
        createTodoAndGetId(accountB, "B 동일 카테고리 To-do", "전공", "LOW", "2026-12-10", 40, null);

    Map<String, Object> beforeDeletedRowA = findTodoRowById(deletedTodoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(activeTodoIdB);

    // when
    mockMvc
        .perform(
            patch(CATEGORY_PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "심화전공"))))
        .andExpect(status().isOk());

    assertThat(findTodoRowById(activeTodoIdA).get("name")).isEqualTo("심화전공");
    assertThat(findTodoRowById(deletedTodoIdA)).isEqualTo(beforeDeletedRowA);
    assertThat(findTodoRowById(activeTodoIdB)).isEqualTo(beforeRowB);

    mockMvc
        .perform(
            delete(CATEGORY_PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    // then
    assertThat(findTodoRowById(activeTodoIdA).get("name")).isEqualTo("");
    mockMvc
        .perform(
            get(PATH + "/{todoId}", activeTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value(""));

    assertThat(findTodoRowById(deletedTodoIdA)).isEqualTo(beforeDeletedRowA);
    assertThat(findTodoRowById(activeTodoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-36: 동일 생성 시각·동일 예상 시간·우선순위 동률 fixture에서 기본·ESTIMATED_MINUTES·PRIORITY 정렬과 기본 페이지(0, 20)·name 필드를 검증한다")
  void sortsTodoListDeterministicallyAcrossTieBreakersAndDefaultPagination() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "교양");
    createCategory(accountB, "전공");

    long id1 = createTodoAndGetId(accountA, "초기 HIGH 30분 선행", "전공", "HIGH", "2026-12-10", 30, null);
    long id2 = createTodoAndGetId(accountA, "초기 HIGH 30분 후행", "교양", "HIGH", "2026-12-10", 30, null);
    long id3 =
        createTodoAndGetId(accountA, "초기 MEDIUM 30분", "전공", "MEDIUM", "2026-12-10", 30, null);
    long id4 = createTodoAndGetId(accountA, "최신 LOW 30분", "전공", "LOW", "2026-12-10", 30, null);
    long id5 = createTodoAndGetId(accountA, "최신 HIGH 60분", "교양", "HIGH", "2026-12-10", 60, null);
    long todoIdB = createTodoAndGetId(accountB, "B 대조군 10분", "전공", "HIGH", "2026-12-10", 10, null);

    LocalDateTime earlyCreatedAt = LocalDateTime.of(2026, 12, 1, 10, 0, 0);
    LocalDateTime lateCreatedAt = LocalDateTime.of(2026, 12, 1, 12, 0, 0);
    jdbcTemplate.update(
        "UPDATE todos SET created_at = ? WHERE todo_id IN (?, ?, ?)",
        earlyCreatedAt,
        id1,
        id2,
        id3);
    jdbcTemplate.update(
        "UPDATE todos SET created_at = ? WHERE todo_id IN (?, ?)", lateCreatedAt, id4, id5);

    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    // when
    MvcResult defaultResult =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(20))
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andExpect(jsonPath("$.data.todo.length()").value(5))
            .andReturn();

    MvcResult estimatedResult =
        mockMvc
            .perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("sort", "ESTIMATED_MINUTES"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andReturn();

    MvcResult priorityResult =
        mockMvc
            .perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("sort", "PRIORITY"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(5))
            .andReturn();

    // then
    assertThat(extractTodoIds(defaultResult))
        .containsExactly(id5, id4, id2, id1, id3)
        .doesNotContain(todoIdB);
    assertThat(extractTodoIds(estimatedResult))
        .containsExactly(id4, id2, id1, id3, id5)
        .doesNotContain(todoIdB);
    assertThat(extractTodoIds(priorityResult))
        .containsExactly(id5, id2, id1, id3, id4)
        .doesNotContain(todoIdB);

    JsonNode defaultItems =
        objectMapper
            .readTree(defaultResult.getResponse().getContentAsString())
            .path("data")
            .path("todo");
    for (JsonNode item : defaultItems) {
      Map<String, Object> dbRow = findTodoRowById(item.path("todoId").asLong());
      assertThat(item.path("name").asText()).isEqualTo(dbRow.get("name"));
      assertThat(item.has("category")).isFalse();
    }
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  @Test
  @DisplayName(
      "BE-EDGE-36: date·status·filter 혼합 조회와 페이지 경계(size=2) 순회 시 누락·중복 없이 totalElements와 전체 항목이 일치하고 범위 초과 페이지는 빈 배열을 반환한다")
  void paginatesFilteredTodoListWithoutMissingOrDuplicateItems() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    String futureReminderAt =
        OffsetDateTime.ofInstant(
                clock.instant().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS), KST_ZONE)
            .toString();

    long todayWithReminder =
        createTodoAndGetId(accountA, "오늘 알림 있음", "전공", "HIGH", "2026-12-10", 30, futureReminderAt);
    long todayNoReminder =
        createTodoAndGetId(accountA, "오늘 알림 없음", "전공", "LOW", "2026-12-10", 20, null);
    long expectedRemHigh =
        createTodoAndGetId(
            accountA, "예정 알림 HIGH", "전공", "HIGH", "2026-12-11", 40, futureReminderAt);
    long expectedRemMedium =
        createTodoAndGetId(
            accountA, "예정 알림 MEDIUM", "전공", "MEDIUM", "2026-12-12", 50, futureReminderAt);
    long expectedRemLow =
        createTodoAndGetId(accountA, "예정 알림 LOW", "전공", "LOW", "2026-12-13", 60, futureReminderAt);
    long expectedNoRem1 =
        createTodoAndGetId(accountA, "예정 무알림 1", "전공", "HIGH", "2026-12-14", 25, null);
    long expectedNoRem2 =
        createTodoAndGetId(accountA, "예정 무알림 2", "전공", "LOW", "2026-12-15", 35, null);
    long todoBExpectedRem =
        createTodoAndGetId(
            accountB, "B 예정 알림 대조군", "전공", "HIGH", "2026-12-11", 15, futureReminderAt);

    // when
    MvcResult todayResult =
        mockMvc
            .perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("date", "2026-12-10")
                    .param("status", "TODAY"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(2))
            .andReturn();

    MvcResult page0Result =
        mockMvc
            .perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("date", "2026-12-10")
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "PRIORITY")
                    .param("page", "0")
                    .param("size", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(3))
            .andExpect(jsonPath("$.data.todo.length()").value(2))
            .andReturn();

    MvcResult page1Result =
        mockMvc
            .perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("date", "2026-12-10")
                    .param("status", "EXPECTED")
                    .param("filter", "REMINDER")
                    .param("sort", "PRIORITY")
                    .param("page", "1")
                    .param("size", "2"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.totalElements").value(3))
            .andExpect(jsonPath("$.data.todo.length()").value(1))
            .andReturn();

    mockMvc
        .perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("date", "2026-12-10")
                .param("status", "EXPECTED")
                .param("filter", "REMINDER")
                .param("sort", "PRIORITY")
                .param("page", "2")
                .param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(2))
        .andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.todo").isArray())
        .andExpect(jsonPath("$.data.todo.length()").value(0));

    MvcResult noReminderResult =
        mockMvc
            .perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                    .param("date", "2026-12-10")
                    .param("status", "EXPECTED")
                    .param("filter", "NO_REMINDER"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalElements").value(2))
            .andReturn();

    // then
    assertThat(extractTodoIds(todayResult))
        .containsExactlyInAnyOrder(todayWithReminder, todayNoReminder);

    List<Long> combinedPagedIds = new ArrayList<>();
    combinedPagedIds.addAll(extractTodoIds(page0Result));
    combinedPagedIds.addAll(extractTodoIds(page1Result));
    assertThat(combinedPagedIds)
        .containsExactly(expectedRemHigh, expectedRemMedium, expectedRemLow)
        .doesNotContain(todoBExpectedRem);
    assertThat(extractTodoIds(noReminderResult))
        .containsExactlyInAnyOrder(expectedNoRem1, expectedNoRem2)
        .doesNotContain(todoBExpectedRem);
  }

  @Test
  @DisplayName(
      "BE-EDGE-36: 음수 page·0 이하 size·비정수 페이지·잘못된 enum 및 date 형식 목록 요청 시 모두 400 INVALID_REQUEST를 반환하고 데이터를 유지한다")
  void rejectsInvalidTodoListQueryParametersWithBadRequest() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");

    long todoIdA = createTodoAndGetId(accountA, "A 목록 보호 원본", "전공", "HIGH", "2026-12-10", 60, null);
    long todoIdB = createTodoAndGetId(accountB, "B 목록 대조군", "전공", "LOW", "2026-12-10", 30, null);
    Map<String, Object> beforeRowA = findTodoRowById(todoIdA);
    Map<String, Object> beforeRowB = findTodoRowById(todoIdB);

    List<String[]> invalidParams =
        List.of(
            new String[] {"page", "-1"},
            new String[] {"size", "0"},
            new String[] {"size", "-5"},
            new String[] {"page", "abc"},
            new String[] {"size", "xyz"},
            new String[] {"status", "INVALID_STATUS"},
            new String[] {"sort", "INVALID_SORT"},
            new String[] {"filter", "INVALID_FILTER"},
            new String[] {"date", "2027-02-29"},
            new String[] {"date", "2026/12/10"},
            new String[] {"date", "not-a-date"});

    // when
    for (String[] invalidParam : invalidParams) {
      mockMvc
          .perform(
              get(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .param(invalidParam[0], invalidParam[1]))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.data").doesNotExist())
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    // then
    assertThat(findTodoRowById(todoIdA)).isEqualTo(beforeRowA);
    assertThat(findTodoRowById(todoIdB)).isEqualTo(beforeRowB);
  }

  private MvcResult performConcurrentCompletion(
      TestAccount account,
      long todoId,
      boolean isCompleted,
      CountDownLatch readyLatch,
      CountDownLatch startLatch)
      throws Exception {
    readyLatch.countDown();
    if (!startLatch.await(5, TimeUnit.SECONDS)) {
      throw new IllegalStateException("동시 요청 배리어 시작 신호를 받지 못했습니다.");
    }
    return mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", isCompleted))))
        .andReturn();
  }

  private Map<String, Object> validCreatePayload() {
    Map<String, Object> body = new HashMap<>();
    body.put("title", "자료구조 2장 학습");
    body.put("name", "전공");
    body.put("priority", "HIGH");
    body.put("dueDate", "2026-12-10");
    body.put("estimatedMinutes", 60);
    return body;
  }

  private void createTodo(
      TestAccount account,
      String title,
      String categoryName,
      String priority,
      String dueDate,
      int estimatedMinutes)
      throws Exception {
    createTodoWithReminder(account, title, categoryName, priority, dueDate, estimatedMinutes, null);
  }

  private void createTodoWithReminder(
      TestAccount account,
      String title,
      String categoryName,
      String priority,
      String dueDate,
      int estimatedMinutes,
      String reminderAt)
      throws Exception {
    Map<String, Object> body = new HashMap<>();
    body.put("title", title);
    body.put("name", categoryName);
    body.put("priority", priority);
    body.put("dueDate", dueDate);
    body.put("estimatedMinutes", estimatedMinutes);
    if (reminderAt != null) {
      body.put("reminderAt", reminderAt);
    }
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)))
        .andExpect(status().isOk());
  }

  private long createTodoAndGetId(
      TestAccount account,
      String title,
      String categoryName,
      String priority,
      String dueDate,
      int estimatedMinutes,
      String reminderAt)
      throws Exception {
    createTodoWithReminder(
        account, title, categoryName, priority, dueDate, estimatedMinutes, reminderAt);
    Long todoId =
        jdbcTemplate.queryForObject(
            "SELECT MAX(todo_id) FROM todos WHERE users_id = ?", Long.class, account.userId());
    assertThat(todoId).isNotNull();
    return todoId;
  }

  private List<Long> extractTodoIds(MvcResult result) throws Exception {
    JsonNode todosNode =
        objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("todo");
    List<Long> ids = new ArrayList<>();
    for (JsonNode item : todosNode) {
      ids.add(item.path("todoId").asLong());
    }
    return ids;
  }

  private String seedCompletedFocusSessionWithReflection(
      String userId,
      long todoId,
      LocalDateTime startedAtUtc,
      int focusMinutes,
      String reflectionNote) {
    String sessionId = "session_" + UUID.randomUUID().toString().replace("-", "");
    LocalDateTime endedAtUtc = startedAtUtc.plusMinutes(focusMinutes);
    int focusSeconds = focusMinutes * 60;
    jdbcTemplate.update(
        "INSERT INTO focus_sessions "
            + "(session_id, users_id, last_seen_at, event_version, todo_id, status, "
            + "repeat_count, focus_seconds, break_seconds, started_at, updated_at) "
            + "VALUES (?, ?, ?, 1, ?, 'COMPLETED', 1, ?, 300, ?, ?)",
        sessionId,
        userId,
        endedAtUtc,
        todoId,
        focusSeconds,
        startedAtUtc,
        endedAtUtc);
    jdbcTemplate.update(
        "INSERT INTO focus_rounds "
            + "(session_id, round_no, planned_focus_seconds, planned_break_seconds, started_at, ended_at) "
            + "VALUES (?, 1, ?, 300, ?, ?)",
        sessionId,
        focusSeconds,
        startedAtUtc,
        endedAtUtc);
    Long roundId =
        jdbcTemplate.queryForObject(
            "SELECT round_id FROM focus_rounds WHERE session_id = ? AND round_no = 1",
            Long.class,
            sessionId);
    assertThat(roundId).isNotNull();
    jdbcTemplate.update(
        "INSERT INTO focus_intervals (round_id, kind, started_at, ended_at) "
            + "VALUES (?, 'FOCUS', ?, ?)",
        roundId,
        startedAtUtc,
        endedAtUtc);
    jdbcTemplate.update(
        "INSERT INTO focus_reflections (session_id, note, focus_score, created_at, updated_at) "
            + "VALUES (?, ?, 5, ?, ?)",
        sessionId,
        reflectionNote,
        endedAtUtc,
        endedAtUtc);
    return sessionId;
  }

  @Test
  @DisplayName("To-do 목록 조회 응답의 각 항목에 예상 학습시간(estimatedMinutes)이 포함되어 반환된다")
  void returnsEstimatedMinutesInTodoListResponse() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    createCategory(accountA, "전공");
    LocalDate todayKst = LocalDate.now(clock.withZone(KST_ZONE));

    long shortTodoId =
        createTodoAndGetId(accountA, "짧은 학습", "전공", "HIGH", todayKst.toString(), 25, null);
    long longTodoId =
        createTodoAndGetId(accountA, "긴 학습", "전공", "MEDIUM", todayKst.toString(), 90, null);

    // when & then
    mockMvc
        .perform(
            get(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .param("date", todayKst.toString())
                .param("status", "TODAY")
                .param("sort", "ESTIMATED_MINUTES"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todo.length()").value(2))
        .andExpect(jsonPath("$.data.todo[0].todoId").value(shortTodoId))
        .andExpect(jsonPath("$.data.todo[0].estimatedMinutes").value(25))
        .andExpect(jsonPath("$.data.todo[1].todoId").value(longTodoId))
        .andExpect(jsonPath("$.data.todo[1].estimatedMinutes").value(90));
  }

  private void updateTodoCompletion(TestAccount account, long todoId, boolean isCompleted)
      throws Exception {
    mockMvc
        .perform(
            patch(PATH + "/{todoId}/completion", todoId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", isCompleted))))
        .andExpect(status().isOk());
  }

  private Map<String, Object> findSingleTodoRow(String userId) {
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT todo_id, users_id, title, name, priority, due_date, estimated_minutes, "
                + "reminder_at, reminder_activated_at, completed_at, deleted_at, "
                + "created_at, updated_at "
                + "FROM todos WHERE users_id = ?",
            userId);
    assertThat(rows).hasSize(1);
    return rows.get(0);
  }

  private Map<String, Object> findTodoRowById(long todoId) {
    return jdbcTemplate.queryForMap(
        "SELECT todo_id, users_id, title, name, priority, due_date, estimated_minutes, "
            + "reminder_at, reminder_activated_at, completed_at, deleted_at, "
            + "created_at, updated_at "
            + "FROM todos WHERE todo_id = ?",
        todoId);
  }

  private void createCategory(TestAccount account, String name) throws Exception {
    mockMvc
        .perform(
            post(CATEGORY_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", name))))
        .andExpect(status().isOk());
  }

  private LocalDate toLocalDate(Object value) {
    if (value instanceof LocalDate localDate) {
      return localDate;
    }
    if (value instanceof Date sqlDate) {
      return sqlDate.toLocalDate();
    }
    throw new IllegalStateException("예상하지 못한 날짜 타입: " + value);
  }

  private LocalDateTime toLocalDateTime(Object value) {
    if (value instanceof LocalDateTime localDateTime) {
      return localDateTime;
    }
    if (value instanceof Timestamp timestamp) {
      return timestamp.toLocalDateTime();
    }
    throw new IllegalStateException("예상하지 못한 시각 타입: " + value);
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
}
