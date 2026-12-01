package com.tomo.focus.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.user.entity.User;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class FocusSessionPersistenceTest {
  @Autowired private EntityManager entityManager;
  @Autowired private FocusSessionRepository focusSessionRepository;

  @Test
  @DisplayName("문자열 기본 키로 집중 세션을 저장하고 활성 상태를 조회한다")
  void savesSessionWithStringIdAndFindsActiveState() {
    // given
    User user = new User(LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(user);
    entityManager.flush();
    FocusSession session =
        new FocusSession(
            "session_01J9ABCDEF",
            user.getId(),
            null,
            4,
            1500,
            300,
            LocalDateTime.now(ZoneOffset.UTC));

    // when
    FocusSession saved = focusSessionRepository.saveAndFlush(session);

    // then
    assertThat(saved.getId()).isEqualTo("session_01J9ABCDEF");
    assertThat(
            focusSessionRepository.existsByUserIdAndStatusIn(
                user.getId(),
                List.of(
                    FocusSessionStatus.FOCUSING,
                    FocusSessionStatus.RESTING,
                    FocusSessionStatus.PAUSED)))
        .isTrue();
  }
}
