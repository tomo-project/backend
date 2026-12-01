package com.tomo.focus.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.user.entity.User;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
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
                    FocusSessionStatus.PAUSED,
                    FocusSessionStatus.AWAITING_EXTENSION)))
        .isTrue();
  }

  @Test
  @DisplayName("종료되지 않은 세션의 To-do를 갱신한다")
  void updatesTodoForNonTerminalSession() {
    // given
    User user = new User(LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(user);
    Todo todo =
        new Todo(
            user.getId(),
            "집중할 일",
            "학습",
            TodoPriority.MEDIUM,
            LocalDate.now(),
            30,
            null,
            LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(todo);
    FocusSession session =
        new FocusSession(
            "session_todo_link",
            user.getId(),
            null,
            4,
            1500,
            300,
            LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(session);
    entityManager.flush();

    // when
    int updatedCount =
        focusSessionRepository.updateTodoId(
            session.getId(),
            user.getId(),
            todo.getId(),
            LocalDateTime.now(ZoneOffset.UTC),
            List.of(FocusSessionStatus.COMPLETED, FocusSessionStatus.STOPPED));

    // then
    assertThat(updatedCount).isEqualTo(1);
    assertThat(focusSessionRepository.findById(session.getId()).orElseThrow().getTodoId())
        .isEqualTo(todo.getId());
  }

  @Test
  @DisplayName("종료 세션의 To-do 갱신은 적용하지 않는다")
  void doesNotUpdateTodoForTerminalSession() {
    // given
    User user = new User(LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(user);
    Todo todo =
        new Todo(
            user.getId(),
            "집중할 일",
            "학습",
            TodoPriority.MEDIUM,
            LocalDate.now(),
            30,
            null,
            LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(todo);
    FocusSession session =
        new FocusSession(
            "session_terminal_link",
            user.getId(),
            null,
            4,
            1500,
            300,
            LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(session);
    entityManager.flush();
    entityManager
        .createNativeQuery(
            "UPDATE focus_sessions SET status = 'STOPPED' WHERE session_id = :sessionId")
        .setParameter("sessionId", session.getId())
        .executeUpdate();

    // when
    int updatedCount =
        focusSessionRepository.updateTodoId(
            session.getId(),
            user.getId(),
            todo.getId(),
            LocalDateTime.now(ZoneOffset.UTC),
            List.of(FocusSessionStatus.COMPLETED, FocusSessionStatus.STOPPED));

    // then
    assertThat(updatedCount).isZero();
    assertThat(focusSessionRepository.findById(session.getId()).orElseThrow().getTodoId()).isNull();
  }
}
