package com.tomo.qa.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
class CategoryQaIntegrationTest {
  private static final String PATH = "/api/v1/category";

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
