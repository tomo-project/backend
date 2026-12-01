package com.tomo.focus.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomo.focus.entity.FocusInterval;
import com.tomo.focus.entity.FocusIntervalKind;
import com.tomo.focus.entity.FocusRound;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.service.FocusCommandService;
import com.tomo.focus.service.FocusSessionOutboxPublisher;
import com.tomo.focus.service.command.StartFocusSessionCommand;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.user.entity.User;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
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
  @Autowired private FocusRoundRepository focusRoundRepository;
  @Autowired private FocusIntervalRepository focusIntervalRepository;
  @Autowired private FocusSessionOutboxRepository focusSessionOutboxRepository;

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

  @Test
  @DisplayName("세션을 시작하면 첫 회차와 FOCUS 구간을 함께 저장한다")
  void startsSessionWithInitialRoundAndFocusInterval() {
    // given
    User user = new User(LocalDateTime.now(ZoneOffset.UTC));
    entityManager.persist(user);
    entityManager.flush();
    Clock clock = Clock.fixed(Instant.parse("2026-10-06T01:00:00Z"), ZoneOffset.UTC);
    FocusCommandService focusCommandService =
        new FocusCommandService(
            focusSessionRepository,
            focusRoundRepository,
            focusIntervalRepository,
            new FocusSessionOutboxPublisher(focusSessionOutboxRepository, new ObjectMapper()),
            clock);

    // when
    String sessionId =
        focusCommandService
            .startSession(new StartFocusSessionCommand(user.getId(), 25, 5, 3, null))
            .sessionId();

    // then
    FocusSession session = focusSessionRepository.findById(sessionId).orElseThrow();
    FocusRound firstRound = focusRoundRepository.findAll().get(0);
    FocusInterval firstInterval = focusIntervalRepository.findAll().get(0);
    assertThat(firstRound.getSessionId()).isEqualTo(sessionId);
    assertThat(firstRound.getRoundNo()).isEqualTo(1);
    assertThat(firstRound.getPlannedFocusSeconds()).isEqualTo(1500);
    assertThat(firstRound.getPlannedBreakSeconds()).isEqualTo(300);
    assertThat(firstRound.getStartedAt()).isEqualTo(session.getStartedAt());
    assertThat(firstInterval.getRoundId()).isEqualTo(firstRound.getId());
    assertThat(firstInterval.getKind()).isEqualTo(FocusIntervalKind.FOCUS);
    assertThat(firstInterval.getStartedAt()).isEqualTo(firstRound.getStartedAt());
    assertThat(firstInterval.getEndedAt()).isNull();
    assertThat(focusSessionOutboxRepository.findAll()).hasSize(1);
    assertThat(focusSessionOutboxRepository.findAll().get(0).getEventVersion()).isEqualTo(1);
  }

  @Test
  @DisplayName("완료된 마지막 회차의 집중시간을 연장하고 회차 종료 시각을 초기화한다")
  void extendsCompletedRoundFocusTime() {
    // given
    LocalDateTime startedAt = LocalDateTime.of(2026, 10, 6, 1, 0);
    User user = new User(startedAt);
    entityManager.persist(user);
    FocusSession session =
        new FocusSession("session_extension_query", user.getId(), null, 1, 1500, 300, startedAt);
    entityManager.persist(session);
    FocusRound round = new FocusRound(session.getId(), 1, 1500, 300, startedAt);
    entityManager.persist(round);
    entityManager.flush();
    entityManager
        .createNativeQuery(
            "UPDATE focus_rounds SET focus_completed_at = :completedAt, ended_at = :endedAt "
                + "WHERE round_id = :roundId")
        .setParameter("completedAt", startedAt)
        .setParameter("endedAt", startedAt)
        .setParameter("roundId", round.getId())
        .executeUpdate();

    // when
    int updatedCount = focusRoundRepository.extendCompletedFocus(round.getId(), 1500, 1800);
    entityManager.clear();

    // then
    FocusRound extendedRound = focusRoundRepository.findById(round.getId()).orElseThrow();
    assertThat(updatedCount).isEqualTo(1);
    assertThat(extendedRound.getPlannedFocusSeconds()).isEqualTo(1800);
    assertThat(extendedRound.getFocusCompletedAt()).isEqualTo(startedAt);
    assertThat(extendedRound.getEndedAt()).isNull();
  }
}
