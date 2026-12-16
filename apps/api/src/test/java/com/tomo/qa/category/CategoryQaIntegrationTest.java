package com.tomo.qa.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomo.category.entity.Category;
import com.tomo.category.exception.CategoryErrorCode;
import com.tomo.category.repository.CategoryRepository;
import com.tomo.category.service.CategoryCommandService;
import com.tomo.common.auth.token.AccessTokenProvider;
import com.tomo.common.exception.BusinessException;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CategoryQaIntegrationTest {
  private static final String PATH = "/api/v1/category";
  private static final String TODO_PATH = "/api/v1/todos";
  private static final ZoneId KST_ZONE = ZoneId.of("Asia/Seoul");

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private AccessTokenProvider accessTokenProvider;
  @Autowired private UserRepository userRepository;
  @Autowired private LoginSessionRepository loginSessionRepository;
  @Autowired private CategoryRepository categoryRepository;
  @Autowired private CategoryCommandService categoryCommandService;
  @Autowired private PlatformTransactionManager transactionManager;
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
  @DisplayName("BE-08-1: 본인 계정에 카테고리를 생성하면 data 없이 200을 반환하고 타 사용자 동명 생성도 허용한다")
  void createsCategoryForOwnerAndAllowsSameNameForOtherUser() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String requestBody = objectMapper.writeValueAsString(Map.of("name", "전공"));

    // when
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    MvcResult listResultA =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.category.length()").value(1))
            .andExpect(jsonPath("$.data.category[0].name").value("전공"))
            .andReturn();

    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    MvcResult listResultB =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.category.length()").value(1))
            .andExpect(jsonPath("$.data.category[0].name").value("전공"))
            .andReturn();

    // then
    JsonNode listJsonA = objectMapper.readTree(listResultA.getResponse().getContentAsString());
    JsonNode listJsonB = objectMapper.readTree(listResultB.getResponse().getContentAsString());
    long categoryIdA = listJsonA.path("data").path("category").get(0).path("categoryId").asLong();
    long categoryIdB = listJsonB.path("data").path("category").get(0).path("categoryId").asLong();

    List<Map<String, Object>> rowsA =
        jdbcTemplate.queryForList(
            "SELECT category_id, users_id, name FROM category WHERE users_id = ?",
            accountA.userId());
    List<Map<String, Object>> rowsB =
        jdbcTemplate.queryForList(
            "SELECT category_id, users_id, name FROM category WHERE users_id = ?",
            accountB.userId());

    assertThat(categoryIdA).isPositive();
    assertThat(categoryIdB).isPositive().isNotEqualTo(categoryIdA);
    assertThat(rowsA).hasSize(1);
    assertThat(((Number) rowsA.get(0).get("category_id")).longValue()).isEqualTo(categoryIdA);
    assertThat(rowsA.get(0).get("name")).isEqualTo("전공");
    assertThat(rowsB).hasSize(1);
    assertThat(((Number) rowsB.get(0).get("category_id")).longValue()).isEqualTo(categoryIdB);
    assertThat(rowsB.get(0).get("name")).isEqualTo("전공");
  }

  @Test
  @DisplayName("BE-08-1: 카테고리 이름은 1~100 코드포인트(이모지 포함)를 허용하고 101 코드포인트는 거부한다")
  void validatesCodePointBoundariesEndToEnd() throws Exception {
    // given
    TestAccount account = createActiveAccount();
    String oneCodePoint = "가";
    String oneEmoji = "👑";
    String hundredEmojis = "👑".repeat(100);
    String hundredOneEmojis = "👑".repeat(101);
    String hundredOneKorean = "가".repeat(101);

    // when
    for (String validName : List.of(oneCodePoint, oneEmoji, hundredEmojis)) {
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("name", validName))))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.success").value(true))
          .andExpect(jsonPath("$.data").doesNotExist());
    }

    for (String invalidName : List.of(hundredOneEmojis, hundredOneKorean)) {
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("name", invalidName))))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_CATEGORY_NAME"));
    }

    // then
    List<String> storedNames =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            String.class,
            account.userId());
    assertThat(storedNames).containsExactly(oneCodePoint, oneEmoji, hundredEmojis);

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(3))
        .andExpect(jsonPath("$.data.category[0].name").value(oneCodePoint))
        .andExpect(jsonPath("$.data.category[1].name").value(oneEmoji))
        .andExpect(jsonPath("$.data.category[2].name").value(hundredEmojis));
  }

  @Test
  @DisplayName("BE-08-1: 앞뒤 공백이나 공백 전용 이름은 거부하고 기존 데이터와 타 사용자 데이터는 유지한다")
  void rejectsSurroundingOrOnlyWhitespaceAndPreservesExistingRows() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "컴퓨터 공학"))))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "전공"))))
        .andExpect(status().isOk());

    List<String> invalidNames =
        List.of("", "   ", "\u00A0", " 전공", "전공 ", " 전공 ", "\t전공", "전공\n", "\u00A0전공", "전공\u00A0");

    // when
    for (String invalidName : invalidNames) {
      mockMvc
          .perform(
              post(PATH)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("name", invalidName))))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_CATEGORY_NAME"));
    }

    // then
    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(rowsA).containsExactly("컴퓨터 공학");
    assertThat(rowsB).containsExactly("전공");
  }

  @Test
  @DisplayName("BE-08-2: 동일 사용자에게 중복 카테고리명 생성 시 409 CATEGORY_ALREADY_EXISTS를 반환하고 타 사용자 데이터는 유지한다")
  void rejectsDuplicateCategoryNameForSameUserAndPreservesOtherUser() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String requestBody = objectMapper.writeValueAsString(Map.of("name", "전공"));
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk());
    Long initialCategoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    Long initialCategoryIdB = findCategoryIdByName(accountB.userId(), "전공");

    // when
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("CATEGORY_ALREADY_EXISTS"));

    // then
    List<Map<String, Object>> rowsA =
        jdbcTemplate.queryForList(
            "SELECT category_id, name FROM category WHERE users_id = ?", accountA.userId());
    List<Map<String, Object>> rowsB =
        jdbcTemplate.queryForList(
            "SELECT category_id, name FROM category WHERE users_id = ?", accountB.userId());
    assertThat(rowsA).hasSize(1);
    assertThat(((Number) rowsA.get(0).get("category_id")).longValue())
        .isEqualTo(initialCategoryIdA);
    assertThat(rowsA.get(0).get("name")).isEqualTo("전공");
    assertThat(rowsB).hasSize(1);
    assertThat(((Number) rowsB.get(0).get("category_id")).longValue())
        .isEqualTo(initialCategoryIdB);
    assertThat(rowsB.get(0).get("name")).isEqualTo("전공");
  }

  @Test
  @DisplayName("BE-08-2: 배리어로 동시 생성 요청 시 1건만 200 성공하고 패자는 409를 반환하며 최종 1건만 저장된다")
  void handlesConcurrentHttpCategoryCreateAndKeepsSingleRow() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    String requestBody = objectMapper.writeValueAsString(Map.of("name", "전공"));
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isOk());

    CountDownLatch readyLatch = new CountDownLatch(2);
    CountDownLatch startLatch = new CountDownLatch(1);
    Callable<HttpOutcome> task =
        () -> {
          readyLatch.countDown();
          assertThat(startLatch.await(5, TimeUnit.SECONDS)).isTrue();
          MvcResult result =
              mockMvc
                  .perform(
                      post(PATH)
                          .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                          .contentType(MediaType.APPLICATION_JSON)
                          .content(requestBody))
                  .andReturn();
          int statusCode = result.getResponse().getStatus();
          JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
          String errorCode = body.path("error").path("code").asText(null);
          return new HttpOutcome(statusCode, errorCode);
        };

    // when
    List<HttpOutcome> outcomes;
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<HttpOutcome> first = executor.submit(task);
      Future<HttpOutcome> second = executor.submit(task);
      assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
      startLatch.countDown();
      outcomes = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
    }

    // then
    List<HttpOutcome> successes =
        outcomes.stream().filter(outcome -> outcome.status() == 200).toList();
    List<HttpOutcome> conflicts =
        outcomes.stream().filter(outcome -> outcome.status() == 409).toList();
    assertThat(successes).hasSize(1);
    assertThat(conflicts).hasSize(1);
    assertThat(conflicts.get(0).errorCode())
        .isIn("CATEGORY_ALREADY_EXISTS", "CONCURRENT_REQUEST_CONFLICT");

    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(rowsA).containsExactly("전공");
    assertThat(rowsB).containsExactly("전공");
  }

  @Test
  @DisplayName(
      "BE-08-2: 사전 중복 검사 통과 후 INSERT 경합으로 UNIQUE 위반이 발생하면 409 CONCURRENT_REQUEST_CONFLICT를 던진다")
  void translatesUniqueConstraintRaceToConcurrentRequestConflict() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "전공"))))
        .andExpect(status().isOk());

    CountDownLatch winnerInsertedLatch = new CountDownLatch(1);
    CountDownLatch commitWinnerLatch = new CountDownLatch(1);
    TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

    // when
    Throwable loserThrown;
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Void> winner =
          executor.submit(
              () -> {
                transactionTemplate.executeWithoutResult(
                    status -> {
                      categoryRepository.saveAndFlush(new Category(accountA.userId(), "전공"));
                      winnerInsertedLatch.countDown();
                      try {
                        assertThat(commitWinnerLatch.await(10, TimeUnit.SECONDS)).isTrue();
                      } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                      }
                    });
                return null;
              });

      assertThat(winnerInsertedLatch.await(5, TimeUnit.SECONDS)).isTrue();

      Future<Throwable> loser =
          executor.submit(
              () ->
                  catchThrowable(
                      () -> categoryCommandService.createCategory(accountA.userId(), "전공")));

      try {
        awaitContendingDmlInProcessList(loser, "insert into category%");
      } finally {
        commitWinnerLatch.countDown();
      }

      winner.get(15, TimeUnit.SECONDS);
      loserThrown = loser.get(15, TimeUnit.SECONDS);
    }

    // then
    assertThat(loserThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(CategoryErrorCode.CONCURRENT_REQUEST_CONFLICT));

    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(rowsA).containsExactly("전공");
    assertThat(rowsB).containsExactly("전공");
  }

  @Test
  @DisplayName("BE-09-1: 본인 카테고리 목록 조회 시 HTTP 200과 본인 카테고리만 DB와 일치하게 반환한다")
  void returnsOnlyOwnersCategoriesMatchingDatabase() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    TestAccount accountEmpty = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "어학");
    createCategory(accountB, "운동");

    List<Map<String, Object>> dbRowsA =
        jdbcTemplate.queryForList(
            "SELECT category_id, name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            accountA.userId());
    List<Map<String, Object>> dbRowsB =
        jdbcTemplate.queryForList(
            "SELECT category_id, name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            accountB.userId());

    // when
    MvcResult resultA =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.meta.requestId").exists())
            .andExpect(jsonPath("$.meta.timestamp").isNotEmpty())
            .andExpect(jsonPath("$.data.category.length()").value(2))
            .andReturn();

    MvcResult resultB =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.category.length()").value(1))
            .andReturn();

    mockMvc
        .perform(
            get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountEmpty.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.category").isArray())
        .andExpect(jsonPath("$.data.category.length()").value(0));

    // then
    JsonNode categoriesA =
        objectMapper
            .readTree(resultA.getResponse().getContentAsString())
            .path("data")
            .path("category");
    JsonNode categoriesB =
        objectMapper
            .readTree(resultB.getResponse().getContentAsString())
            .path("data")
            .path("category");

    assertThat(dbRowsA).hasSize(2);
    assertThat(categoriesA.get(0).path("categoryId").asLong())
        .isEqualTo(((Number) dbRowsA.get(0).get("category_id")).longValue());
    assertThat(categoriesA.get(0).path("name").asText()).isEqualTo(dbRowsA.get(0).get("name"));
    assertThat(categoriesA.get(1).path("categoryId").asLong())
        .isEqualTo(((Number) dbRowsA.get(1).get("category_id")).longValue());
    assertThat(categoriesA.get(1).path("name").asText()).isEqualTo(dbRowsA.get(1).get("name"));
    assertThat(
            List.of(
                categoriesA.get(0).path("name").asText(), categoriesA.get(1).path("name").asText()))
        .containsExactlyInAnyOrder("전공", "어학");

    assertThat(dbRowsB).hasSize(1);
    assertThat(categoriesB.get(0).path("categoryId").asLong())
        .isEqualTo(((Number) dbRowsB.get(0).get("category_id")).longValue());
    assertThat(categoriesB.get(0).path("name").asText()).isEqualTo("운동");
  }

  @Test
  @DisplayName("BE-09-2: 타 사용자의 카테고리가 존재해도 A 목록 조회 시 HTTP 200과 A의 카테고리만 반환한다")
  void excludesOtherUsersCategoriesFromList() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전용카테고리");
    createCategory(accountB, "B전용카테고리");

    Long categoryIdA = findCategoryIdByName(accountA.userId(), "A전용카테고리");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "B전용카테고리");

    // when
    MvcResult resultA =
        mockMvc
            .perform(
                get(PATH)
                    .param("userId", accountB.userId())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.category.length()").value(1))
            .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdA))
            .andExpect(jsonPath("$.data.category[0].name").value("A전용카테고리"))
            .andReturn();

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdB))
        .andExpect(jsonPath("$.data.category[0].name").value("B전용카테고리"));

    // then
    String responseBodyA = resultA.getResponse().getContentAsString();
    assertThat(responseBodyA).doesNotContain("B전용카테고리");
    assertThat(categoryIdA).isNotEqualTo(categoryIdB);
  }

  @Test
  @DisplayName("BE-09-2: 본인 카테고리가 0건이고 타 사용자만 카테고리를 보유해도 403 없이 HTTP 200과 빈 목록을 반환한다")
  void returnsEmptyListWhenOwnerHasNoCategoriesDespiteOtherUserData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountB, "B전용카테고리");

    // when
    MvcResult resultA =
        mockMvc
            .perform(
                get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.category").isArray())
            .andExpect(jsonPath("$.data.category.length()").value(0))
            .andReturn();

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].name").value("B전용카테고리"));

    // then
    assertThat(resultA.getResponse().getContentAsString()).doesNotContain("B전용카테고리");
    Integer countA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM category WHERE users_id = ?", Integer.class, accountA.userId());
    Integer countB =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM category WHERE users_id = ?", Integer.class, accountB.userId());
    assertThat(countA).isZero();
    assertThat(countB).isEqualTo(1);
  }

  @Test
  @DisplayName("BE-10-1: 본인 카테고리명을 수정하면 200을 반환하고 본인의 미삭제 연결 To-do만 새 이름으로 동기화한다")
  void updatesOwnCategoryNameAndSyncsOnlyOwnActiveTodos() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "교양");
    createCategory(accountB, "전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    Long otherCategoryIdA = findCategoryIdByName(accountA.userId(), "교양");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "전공");

    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "자료구조 과제", "전공", dueDate);
    createTodo(accountA, "삭제된 전공 과제", "전공", dueDate);
    createTodo(accountA, "영어 회화", "교양", dueDate);
    createTodo(accountB, "B 전공 과제", "전공", dueDate);

    Long activeMajorTodoIdA = findTodoIdByTitle(accountA.userId(), "자료구조 과제");
    Long deletedMajorTodoIdA = findTodoIdByTitle(accountA.userId(), "삭제된 전공 과제");
    Long otherCategoryTodoIdA = findTodoIdByTitle(accountA.userId(), "영어 회화");
    Long todoIdB = findTodoIdByTitle(accountB.userId(), "B 전공 과제");

    mockMvc
        .perform(
            delete(TODO_PATH + "/{todoId}", deletedMajorTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    Map<Long, String> todoNamesBeforeA = fetchTodoListCategoryNames(accountA);
    assertThat(todoNamesBeforeA)
        .containsEntry(activeMajorTodoIdA, "전공")
        .containsEntry(otherCategoryTodoIdA, "교양")
        .doesNotContainKey(deletedMajorTodoIdA);
    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", activeMajorTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("전공"));
    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("전공"));

    // when
    mockMvc
        .perform(
            patch(PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "전공심화"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(2))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdA))
        .andExpect(jsonPath("$.data.category[0].name").value("전공심화"))
        .andExpect(jsonPath("$.data.category[1].categoryId").value(otherCategoryIdA))
        .andExpect(jsonPath("$.data.category[1].name").value("교양"));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdB))
        .andExpect(jsonPath("$.data.category[0].name").value("전공"));

    Map<Long, String> todoNamesAfterA = fetchTodoListCategoryNames(accountA);
    assertThat(todoNamesAfterA)
        .containsEntry(activeMajorTodoIdA, "전공심화")
        .containsEntry(otherCategoryTodoIdA, "교양")
        .doesNotContainKey(deletedMajorTodoIdA);

    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", activeMajorTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("전공심화"));
    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", otherCategoryTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("교양"));

    Map<Long, String> todoNamesAfterB = fetchTodoListCategoryNames(accountB);
    assertThat(todoNamesAfterB).containsEntry(todoIdB, "전공");
    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("전공"));

    Map<String, Object> deletedTodoRow =
        jdbcTemplate.queryForMap(
            "SELECT name, deleted_at FROM todos WHERE todo_id = ?", deletedMajorTodoIdA);
    assertThat(deletedTodoRow.get("name")).isEqualTo("전공");
    assertThat(deletedTodoRow.get("deleted_at")).isNotNull();

    List<String> categoryNamesDbA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            String.class,
            accountA.userId());
    List<String> categoryNamesDbB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            String.class,
            accountB.userId());
    assertThat(categoryNamesDbA).containsExactly("전공심화", "교양");
    assertThat(categoryNamesDbB).containsExactly("전공");
  }

  @Test
  @DisplayName("BE-10-1: 카테고리명을 100 코드포인트 이모지로 수정해도 200을 반환하고 연결 To-do까지 동기화한다")
  void updatesOwnCategoryNameToHundredCodePointEmojiAndSyncsTodo() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    createCategory(accountA, "전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "이모지 카테고리 과제", "전공", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "이모지 카테고리 과제");
    String hundredEmojis = "👑".repeat(100);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", hundredEmojis))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    // then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category[0].name").value(hundredEmojis));

    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value(hundredEmojis));

    String storedCategoryName =
        jdbcTemplate.queryForObject(
            "SELECT name FROM category WHERE category_id = ?", String.class, categoryIdA);
    String storedTodoCategoryName =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdA);
    assertThat(storedCategoryName).isEqualTo(hundredEmojis);
    assertThat(storedTodoCategoryName).isEqualTo(hundredEmojis);
  }

  @Test
  @DisplayName("BE-10-2: 다른 사용자 소유 카테고리 수정 시 403 CATEGORY_UPDATE_FORBIDDEN을 반환하고 B의 데이터는 유지한다")
  void rejectsUpdatingOtherUsersCategoryWithForbiddenAndPreservesData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "A전공");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "B전공");

    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "A 과제", "A전공", dueDate);
    createTodo(accountB, "B 과제", "B전공", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "A 과제");
    Long todoIdB = findTodoIdByTitle(accountB.userId(), "B 과제");

    Object updatedAtBeforeB =
        jdbcTemplate.queryForObject(
            "SELECT updated_at FROM category WHERE category_id = ?", Object.class, categoryIdB);

    // when
    mockMvc
        .perform(
            patch(PATH + "/{categoryId}", categoryIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "변조"))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("CATEGORY_UPDATE_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdA))
        .andExpect(jsonPath("$.data.category[0].name").value("A전공"));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdB))
        .andExpect(jsonPath("$.data.category[0].name").value("B전공"));

    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("B전공"));
    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("A전공"));

    Map<String, Object> categoryRowB =
        jdbcTemplate.queryForMap(
            "SELECT name, updated_at FROM category WHERE category_id = ?", categoryIdB);
    String todoCategoryDbB =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdB);
    assertThat(categoryRowB.get("name")).isEqualTo("B전공");
    assertThat(categoryRowB.get("updated_at")).isEqualTo(updatedAtBeforeB);
    assertThat(todoCategoryDbB).isEqualTo("B전공");
  }

  @Test
  @DisplayName("BE-10-2: 존재하지 않는 카테고리 ID 수정 시 403이 아닌 404 CATEGORY_NOT_FOUND로 구분해 반환한다")
  void returnsNotFoundWhenUpdatingNonExistentCategoryId() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "A전공");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "B전공");
    long nonExistentCategoryId = Math.max(categoryIdA, categoryIdB) + 999_999L;

    // when
    mockMvc
        .perform(
            patch(PATH + "/{categoryId}", nonExistentCategoryId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "변조"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("CATEGORY_NOT_FOUND"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(rowsA).containsExactly("A전공");
    assertThat(rowsB).containsExactly("B전공");
  }

  @Test
  @DisplayName("BE-11-1: To-do 미연결 본인 카테고리를 삭제하면 data 없이 200을 반환하고 대상만 삭제한다")
  void deletesOwnUnlinkedCategoryWithoutDataAndPreservesOtherUser() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "교양");
    createCategory(accountB, "전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    Long otherCategoryIdA = findCategoryIdByName(accountA.userId(), "교양");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "전공");

    // when
    mockMvc
        .perform(
            delete(PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(otherCategoryIdA))
        .andExpect(jsonPath("$.data.category[0].name").value("교양"));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdB))
        .andExpect(jsonPath("$.data.category[0].name").value("전공"));

    Integer deletedRowCount =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM category WHERE category_id = ?", Integer.class, categoryIdA);
    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            String.class,
            accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            String.class,
            accountB.userId());
    assertThat(deletedRowCount).isZero();
    assertThat(rowsA).containsExactly("교양");
    assertThat(rowsB).containsExactly("전공");
  }

  @Test
  @DisplayName("BE-11-1: 본인 카테고리를 삭제하면 본인의 미삭제 연관 To-do name만 빈 문자열로 초기화하고 B와 삭제된 To-do는 유지한다")
  void deletesOwnCategoryAndClearsOnlyOwnActiveTodosToEmptyString() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "교양");
    createCategory(accountB, "전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    Long otherCategoryIdA = findCategoryIdByName(accountA.userId(), "교양");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "전공");

    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "자료구조 과제", "전공", dueDate);
    createTodo(accountA, "삭제된 전공 과제", "전공", dueDate);
    createTodo(accountA, "영어 회화", "교양", dueDate);
    createTodo(accountB, "B 전공 과제", "전공", dueDate);

    Long activeMajorTodoIdA = findTodoIdByTitle(accountA.userId(), "자료구조 과제");
    Long deletedMajorTodoIdA = findTodoIdByTitle(accountA.userId(), "삭제된 전공 과제");
    Long otherCategoryTodoIdA = findTodoIdByTitle(accountA.userId(), "영어 회화");
    Long todoIdB = findTodoIdByTitle(accountB.userId(), "B 전공 과제");

    mockMvc
        .perform(
            delete(TODO_PATH + "/{todoId}", deletedMajorTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    // when
    mockMvc
        .perform(
            delete(PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(otherCategoryIdA))
        .andExpect(jsonPath("$.data.category[0].name").value("교양"));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdB))
        .andExpect(jsonPath("$.data.category[0].name").value("전공"));

    Map<Long, String> todoNamesAfterA = fetchTodoListCategoryNames(accountA);
    assertThat(todoNamesAfterA)
        .containsEntry(activeMajorTodoIdA, "")
        .containsEntry(otherCategoryTodoIdA, "교양")
        .doesNotContainKey(deletedMajorTodoIdA);

    MvcResult activeTodoDetailA =
        mockMvc
            .perform(
                get(TODO_PATH + "/{todoId}", activeMajorTodoIdA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.name").value(""))
            .andReturn();
    JsonNode activeTodoNameNode =
        objectMapper
            .readTree(activeTodoDetailA.getResponse().getContentAsString())
            .path("data")
            .path("name");
    assertThat(activeTodoNameNode.isTextual()).isTrue();
    assertThat(activeTodoNameNode.asText()).isEmpty();

    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", otherCategoryTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("교양"));

    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("전공"));

    String activeTodoDbNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, activeMajorTodoIdA);
    Map<String, Object> deletedTodoRowA =
        jdbcTemplate.queryForMap(
            "SELECT name, deleted_at FROM todos WHERE todo_id = ?", deletedMajorTodoIdA);
    String todoDbNameB =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdB);
    assertThat(activeTodoDbNameA).isNotNull().isEmpty();
    assertThat(deletedTodoRowA.get("name")).isEqualTo("전공");
    assertThat(deletedTodoRowA.get("deleted_at")).isNotNull();
    assertThat(todoDbNameB).isEqualTo("전공");
  }

  @Test
  @DisplayName("BE-11-2: 다른 사용자 소유 카테고리 삭제 시 403 CATEGORY_DELETE_FORBIDDEN을 반환하고 B의 데이터는 유지한다")
  void rejectsDeletingOtherUsersCategoryWithForbiddenAndPreservesData() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "A전공");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "B전공");

    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "A 과제", "A전공", dueDate);
    createTodo(accountB, "B 과제", "B전공", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "A 과제");
    Long todoIdB = findTodoIdByTitle(accountB.userId(), "B 과제");

    Object updatedAtBeforeB =
        jdbcTemplate.queryForObject(
            "SELECT updated_at FROM category WHERE category_id = ?", Object.class, categoryIdB);

    // when
    mockMvc
        .perform(
            delete(PATH + "/{categoryId}", categoryIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("CATEGORY_DELETE_FORBIDDEN"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdA))
        .andExpect(jsonPath("$.data.category[0].name").value("A전공"));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].categoryId").value(categoryIdB))
        .andExpect(jsonPath("$.data.category[0].name").value("B전공"));

    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdB)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("B전공"));
    mockMvc
        .perform(
            get(TODO_PATH + "/{todoId}", todoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("A전공"));

    Map<String, Object> categoryRowB =
        jdbcTemplate.queryForMap(
            "SELECT name, updated_at FROM category WHERE category_id = ?", categoryIdB);
    String todoCategoryDbB =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdB);
    assertThat(categoryRowB.get("name")).isEqualTo("B전공");
    assertThat(categoryRowB.get("updated_at")).isEqualTo(updatedAtBeforeB);
    assertThat(todoCategoryDbB).isEqualTo("B전공");
  }

  @Test
  @DisplayName("BE-11-2: 카테고리 삭제 시 ID 형식이 유효하지 않으면 400 INVALID_CATEGORY_ID를 반환한다")
  void rejectsDeletingCategoryWithInvalidIdFormat() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B전공");
    List<String> invalidCategoryIds = List.of("abc", "0", "-1", "99999999999999999999");

    // when
    for (String invalidId : invalidCategoryIds) {
      mockMvc
          .perform(
              delete(PATH + "/{categoryId}", invalidId)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_CATEGORY_ID"))
          .andExpect(jsonPath("$.meta.requestId").exists())
          .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());
    }

    // then
    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(rowsA).containsExactly("A전공");
    assertThat(rowsB).containsExactly("B전공");
  }

  @Test
  @DisplayName("BE-11-2: 존재하지 않는 카테고리 ID 삭제 시 403이 아닌 404 CATEGORY_NOT_FOUND로 구분해 반환한다")
  void returnsNotFoundWhenDeletingNonExistentCategoryId() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "A전공");
    createCategory(accountB, "B전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "A전공");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "B전공");
    long nonExistentCategoryId = Math.max(categoryIdA, categoryIdB) + 999_999L;

    // when
    mockMvc
        .perform(
            delete(PATH + "/{categoryId}", nonExistentCategoryId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("CATEGORY_NOT_FOUND"))
        .andExpect(jsonPath("$.meta.requestId").exists())
        .andExpect(jsonPath("$.meta.timestamp").isNotEmpty());

    // then
    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountA.userId());
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(rowsA).containsExactly("A전공");
    assertThat(rowsB).containsExactly("B전공");
  }

  @Test
  @DisplayName(
      "BE-EDGE-34: 수정 시 101 코드포인트·공백·동명·중복 rename은 거부하고 타 사용자 이름 rename은 허용하며 연결 To-do 일관성을 유지한다")
  void rejectsInvalidNameBoundariesAndDuplicateRenamesWhilePreservingConsistency()
      throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountA, "어학");
    createCategory(accountB, "B전용");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    Long categoryIdB = findCategoryIdByName(accountB.userId(), "B전용");

    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "자료구조 과제", "전공", dueDate);
    createTodo(accountB, "B 과제", "B전용", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "자료구조 과제");
    Long todoIdB = findTodoIdByTitle(accountB.userId(), "B 과제");

    List<String> invalidNames =
        List.of(
            "",
            "   ",
            "\u00A0",
            " 전공",
            "전공 ",
            " 전공 ",
            "\t전공",
            "전공\n",
            "\u00A0전공",
            "전공\u00A0",
            "가".repeat(101),
            "👑".repeat(101));

    // when
    for (String invalidName : invalidNames) {
      mockMvc
          .perform(
              patch(PATH + "/{categoryId}", categoryIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("name", invalidName))))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    for (String duplicateName : List.of("전공", "어학")) {
      mockMvc
          .perform(
              patch(PATH + "/{categoryId}", categoryIdA)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("name", duplicateName))))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.success").value(false))
          .andExpect(jsonPath("$.error.code").value("CATEGORY_ALREADY_EXISTS"));
    }

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT name FROM category WHERE category_id = ?", String.class, categoryIdA))
        .isEqualTo("전공");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdA))
        .isEqualTo("전공");

    mockMvc
        .perform(
            patch(PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "B전용"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data").doesNotExist());

    // then
    List<String> rowsA =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ? ORDER BY category_id ASC",
            String.class,
            accountA.userId());
    String todoNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdA);
    String categoryNameB =
        jdbcTemplate.queryForObject(
            "SELECT name FROM category WHERE category_id = ?", String.class, categoryIdB);
    String todoNameB =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdB);
    assertThat(rowsA).containsExactly("B전용", "어학");
    assertThat(todoNameA).isEqualTo("B전용");
    assertThat(categoryNameB).isEqualTo("B전용");
    assertThat(todoNameB).isEqualTo("B전용");
  }

  @Test
  @DisplayName("BE-EDGE-34: 동시 카테고리 수정으로 조건부 갱신이 실패하면 409 CATEGORY_UPDATE_CONFLICT를 반환한다")
  void throwsUpdateConflictOnConcurrentCategoryRenameRaceInMySql() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "전공 과제", "전공", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "전공 과제");

    CountDownLatch winnerUpdatedLatch = new CountDownLatch(1);
    CountDownLatch commitWinnerLatch = new CountDownLatch(1);
    TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

    // when
    Throwable loserThrown;
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Void> winner =
          executor.submit(
              () -> {
                transactionTemplate.executeWithoutResult(
                    status -> {
                      categoryCommandService.updateCategory(accountA.userId(), categoryIdA, "선행수정");
                      winnerUpdatedLatch.countDown();
                      try {
                        assertThat(commitWinnerLatch.await(10, TimeUnit.SECONDS)).isTrue();
                      } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                      }
                    });
                return null;
              });

      assertThat(winnerUpdatedLatch.await(5, TimeUnit.SECONDS)).isTrue();

      Future<Throwable> loser =
          executor.submit(
              () ->
                  catchThrowable(
                      () ->
                          categoryCommandService.updateCategory(
                              accountA.userId(), categoryIdA, "후행수정")));

      try {
        awaitContendingDmlInProcessList(loser, "update category%");
      } finally {
        commitWinnerLatch.countDown();
      }

      winner.get(15, TimeUnit.SECONDS);
      loserThrown = loser.get(15, TimeUnit.SECONDS);
    }

    // then
    assertThat(loserThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(CategoryErrorCode.CATEGORY_UPDATE_CONFLICT));

    String categoryNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM category WHERE category_id = ?", String.class, categoryIdA);
    String todoNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdA);
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(categoryNameA).isEqualTo("선행수정");
    assertThat(todoNameA).isEqualTo("선행수정");
    assertThat(rowsB).containsExactly("전공");
  }

  @Test
  @DisplayName("BE-EDGE-34: 카테고리 수정 중 UNIQUE 제약 경합이 발생하면 409 CATEGORY_UPDATE_CONFLICT를 반환한다")
  void throwsUpdateConflictOnUniqueConstraintRaceDuringRenameInMySql() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "목표이름");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "전공 과제", "전공", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "전공 과제");

    CountDownLatch winnerInsertedLatch = new CountDownLatch(1);
    CountDownLatch commitWinnerLatch = new CountDownLatch(1);
    TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

    // when
    Throwable loserThrown;
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Void> winner =
          executor.submit(
              () -> {
                transactionTemplate.executeWithoutResult(
                    status -> {
                      categoryRepository.saveAndFlush(new Category(accountA.userId(), "목표이름"));
                      winnerInsertedLatch.countDown();
                      try {
                        assertThat(commitWinnerLatch.await(10, TimeUnit.SECONDS)).isTrue();
                      } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                      }
                    });
                return null;
              });

      assertThat(winnerInsertedLatch.await(5, TimeUnit.SECONDS)).isTrue();

      Future<Throwable> loser =
          executor.submit(
              () ->
                  catchThrowable(
                      () ->
                          categoryCommandService.updateCategory(
                              accountA.userId(), categoryIdA, "목표이름")));

      try {
        awaitContendingDmlInProcessList(loser, "update category%");
      } finally {
        commitWinnerLatch.countDown();
      }

      winner.get(15, TimeUnit.SECONDS);
      loserThrown = loser.get(15, TimeUnit.SECONDS);
    }

    // then
    assertThat(loserThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(CategoryErrorCode.CATEGORY_UPDATE_CONFLICT));

    String categoryNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM category WHERE category_id = ?", String.class, categoryIdA);
    String todoNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdA);
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    assertThat(categoryNameA).isEqualTo("전공");
    assertThat(todoNameA).isEqualTo("전공");
    assertThat(rowsB).containsExactly("목표이름");
  }

  @Test
  @DisplayName(
      "BE-EDGE-34: 카테고리 삭제 조회 후 경합은 409 CATEGORY_DELETE_CONFLICT를, 사전에 없으면 404 CATEGORY_NOT_FOUND를 반환한다")
  void throwsDeleteConflictOnConcurrentDeleteRaceAndNotFoundAfterCommitInMySql() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    createCategory(accountA, "전공");
    createCategory(accountB, "전공");
    Long categoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    LocalDate dueDate = LocalDate.now(clock.withZone(KST_ZONE));
    createTodo(accountA, "전공 과제", "전공", dueDate);
    createTodo(accountB, "B 전공 과제", "전공", dueDate);
    Long todoIdA = findTodoIdByTitle(accountA.userId(), "전공 과제");
    Long todoIdB = findTodoIdByTitle(accountB.userId(), "B 전공 과제");

    CountDownLatch winnerDeletedLatch = new CountDownLatch(1);
    CountDownLatch commitWinnerLatch = new CountDownLatch(1);
    TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

    // when
    Throwable loserThrown;
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Void> winner =
          executor.submit(
              () -> {
                transactionTemplate.executeWithoutResult(
                    status -> {
                      categoryCommandService.deleteCategory(accountA.userId(), categoryIdA);
                      winnerDeletedLatch.countDown();
                      try {
                        assertThat(commitWinnerLatch.await(10, TimeUnit.SECONDS)).isTrue();
                      } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                      }
                    });
                return null;
              });

      assertThat(winnerDeletedLatch.await(5, TimeUnit.SECONDS)).isTrue();

      Future<Throwable> loser =
          executor.submit(
              () ->
                  catchThrowable(
                      () -> categoryCommandService.deleteCategory(accountA.userId(), categoryIdA)));

      try {
        awaitContendingDmlInProcessList(loser, "delete%from category%");
      } finally {
        commitWinnerLatch.countDown();
      }

      winner.get(15, TimeUnit.SECONDS);
      loserThrown = loser.get(15, TimeUnit.SECONDS);
    }

    mockMvc
        .perform(
            delete(PATH + "/{categoryId}", categoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("CATEGORY_NOT_FOUND"));

    // then
    assertThat(loserThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(CategoryErrorCode.CATEGORY_DELETE_CONFLICT));

    Integer remainingCountA =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM category WHERE category_id = ?", Integer.class, categoryIdA);
    String todoNameA =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdA);
    List<String> rowsB =
        jdbcTemplate.queryForList(
            "SELECT name FROM category WHERE users_id = ?", String.class, accountB.userId());
    String todoNameB =
        jdbcTemplate.queryForObject(
            "SELECT name FROM todos WHERE todo_id = ?", String.class, todoIdB);
    assertThat(remainingCountA).isZero();
    assertThat(todoNameA).isNotNull().isEmpty();
    assertThat(rowsB).containsExactly("전공");
    assertThat(todoNameB).isEqualTo("전공");
  }

  @Test
  @DisplayName(
      "카테고리 목록 조회는 본인 소유 미삭제 To-do 개수(todoCount)를 카테고리별로 정확히 반환하며 삭제된 To-do와 타 사용자 To-do는 제외한다")
  void returnsTodoCountPerCategoryExcludingSoftDeletedAndOtherUsers() throws Exception {
    // given
    TestAccount accountA = createActiveAccount();
    TestAccount accountB = createActiveAccount();
    LocalDate dueDate = LocalDate.of(2026, 10, 13);

    createCategory(accountA, "전공");
    createCategory(accountA, "교양");
    createCategory(accountA, "Eng");
    createCategory(accountB, "전공");

    createTodo(accountA, "미완료 전공 To-do 1", "전공", dueDate);
    createTodo(accountA, "미완료 전공 To-do 2", "전공", dueDate);
    createTodo(accountA, "완료 전공 To-do", "전공", dueDate);
    createTodo(accountA, "삭제될 전공 To-do", "전공", dueDate);
    createTodo(accountA, "대소문자 다른 영어 To-do", "eng", dueDate);
    createTodo(accountB, "B 전공 To-do 1", "전공", dueDate);
    createTodo(accountB, "B 전공 To-do 2", "전공", dueDate);

    Long completedTodoIdA = findTodoIdByTitle(accountA.userId(), "완료 전공 To-do");
    Long deletedTodoIdA = findTodoIdByTitle(accountA.userId(), "삭제될 전공 To-do");
    mockMvc
        .perform(
            patch(TODO_PATH + "/{todoId}/completion", completedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("isCompleted", true))))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            delete(TODO_PATH + "/{todoId}", deletedTodoIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk());

    // when & then
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(3))
        .andExpect(jsonPath("$.data.category[0].name").value("전공"))
        .andExpect(jsonPath("$.data.category[0].todoCount").value(3))
        .andExpect(jsonPath("$.data.category[1].name").value("교양"))
        .andExpect(jsonPath("$.data.category[1].todoCount").value(0))
        .andExpect(jsonPath("$.data.category[2].name").value("Eng"))
        .andExpect(jsonPath("$.data.category[2].todoCount").value(1));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountB.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category.length()").value(1))
        .andExpect(jsonPath("$.data.category[0].name").value("전공"))
        .andExpect(jsonPath("$.data.category[0].todoCount").value(2));

    Long majorCategoryIdA = findCategoryIdByName(accountA.userId(), "전공");
    mockMvc
        .perform(
            patch(PATH + "/{categoryId}", majorCategoryIdA)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", "전공심화"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accountA.accessToken()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.category[0].name").value("전공심화"))
        .andExpect(jsonPath("$.data.category[0].todoCount").value(3))
        .andExpect(jsonPath("$.data.category[1].name").value("교양"))
        .andExpect(jsonPath("$.data.category[1].todoCount").value(0));
  }

  private void awaitContendingDmlInProcessList(Future<?> contender, String sqlPattern)
      throws InterruptedException {
    long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadlineNanos) {
      Integer activeStatements =
          jdbcTemplate.queryForObject(
              "SELECT COUNT(*) FROM information_schema.processlist "
                  + "WHERE COMMAND = 'Query' AND LOWER(INFO) LIKE ?",
              Integer.class,
              sqlPattern);
      if (activeStatements != null && activeStatements > 0) {
        return;
      }
      if (contender.isDone()) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(20);
    }
    throw new AssertionError("경합 트랜잭션이 대상 DML 실행 대기에 진입하지 못했습니다: " + sqlPattern);
  }

  private void createCategory(TestAccount account, String name) throws Exception {
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", name))))
        .andExpect(status().isOk());
  }

  private void createTodo(TestAccount account, String title, String categoryName, LocalDate dueDate)
      throws Exception {
    Map<String, Object> payload = new HashMap<>();
    payload.put("title", title);
    payload.put("name", categoryName);
    payload.put("priority", "HIGH");
    payload.put("dueDate", dueDate.toString());
    payload.put("estimatedMinutes", 60);

    mockMvc
        .perform(
            post(TODO_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload)))
        .andExpect(status().isOk());
  }

  private Long findCategoryIdByName(String userId, String name) {
    return jdbcTemplate.queryForObject(
        "SELECT category_id FROM category WHERE users_id = ? AND name = ?",
        Long.class,
        userId,
        name);
  }

  private Long findTodoIdByTitle(String userId, String title) {
    return jdbcTemplate.queryForObject(
        "SELECT todo_id FROM todos WHERE users_id = ? AND title = ?", Long.class, userId, title);
  }

  private Map<Long, String> fetchTodoListCategoryNames(TestAccount account) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get(TODO_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken()))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode items =
        objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("todo");
    Map<Long, String> namesById = new HashMap<>();
    for (JsonNode item : items) {
      JsonNode nameNode = item.path("name");
      assertThat(nameNode.isTextual()).isTrue();
      namesById.put(item.path("todoId").asLong(), nameNode.asText());
    }
    return namesById;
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

  private record HttpOutcome(int status, String errorCode) {}
}
