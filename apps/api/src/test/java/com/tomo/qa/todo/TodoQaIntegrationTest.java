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
