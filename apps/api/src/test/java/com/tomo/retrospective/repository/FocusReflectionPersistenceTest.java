package com.tomo.retrospective.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.tomo.common.exception.BusinessException;
import com.tomo.focus.entity.FocusSession;
import com.tomo.focus.entity.FocusSessionStatus;
import com.tomo.focus.repository.FocusIntervalRepository;
import com.tomo.focus.repository.FocusRoundRepository;
import com.tomo.focus.repository.FocusSessionRepository;
import com.tomo.focus.service.FocusQueryService;
import com.tomo.focus.service.model.FocusSessionPeriod;
import com.tomo.focus.service.model.FocusSessionSummaryPage;
import com.tomo.focus.service.query.FocusSessionListQuery;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.entity.FocusReflection;
import com.tomo.retrospective.entity.ReflectionDistraction;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.service.RetrospectiveCommandService;
import com.tomo.retrospective.service.RetrospectiveFacade;
import com.tomo.retrospective.service.command.CreateFocusReflectionCommand;
import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import com.tomo.user.entity.User;
import jakarta.persistence.EntityManager;
import java.time.Clock;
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
import org.springframework.test.util.ReflectionTestUtils;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class FocusReflectionPersistenceTest {
  @Autowired private EntityManager entityManager;
  @Autowired private FocusSessionRepository focusSessionRepository;
  @Autowired private FocusRoundRepository focusRoundRepository;
  @Autowired private FocusIntervalRepository focusIntervalRepository;
  @Autowired private FocusReflectionRepository focusReflectionRepository;
  @Autowired private ReflectionDistractionRepository reflectionDistractionRepository;

  @Test
  @DisplayName("종료된 집중 세션에 회고와 방해요소를 MySQL에 저장하고 세션 목록 조회에 한 줄 회고가 반영된다")
  void persistsReflectionAndDistractionsAndExposesNoteInSessionList() {
    // given
    LocalDateTime sessionStartedAt = LocalDateTime.of(2026, 10, 6, 1, 0, 0);
    LocalDateTime reflectionCreatedAt = LocalDateTime.of(2026, 10, 6, 2, 0, 0);
    User user = persistUser(sessionStartedAt);
    FocusSession session =
        persistSession(
            user.getId(), "session_01J9ABCDEF", FocusSessionStatus.COMPLETED, sessionStartedAt);
    Clock clock = Clock.fixed(reflectionCreatedAt.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    FocusQueryService focusQueryService =
        new FocusQueryService(
            focusSessionRepository, focusRoundRepository, focusIntervalRepository, clock);
    RetrospectiveCommandService commandService =
        new RetrospectiveCommandService(
            focusReflectionRepository, reflectionDistractionRepository, clock);
    RetrospectiveFacade facade = new RetrospectiveFacade(commandService, focusQueryService);

    // when
    FocusReflectionCreateResult result =
        facade.createReflection(
            new CreateFocusReflectionCommand(
                user.getId(),
                session.getId(),
                4,
                List.of(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE),
                "택배 도착",
                "계획한 내용을 대부분 완료했다."));
    entityManager.clear();

    // then
    FocusReflection saved = focusReflectionRepository.findById(result.recordId()).orElseThrow();
    List<ReflectionDistraction> savedDistractions =
        reflectionDistractionRepository.findAllByFocusReflectionId(result.recordId());
    FocusSessionSummaryPage sessionPage =
        focusQueryService.getSessionList(
            new FocusSessionListQuery(
                user.getId(), FocusSessionPeriod.DAY, LocalDate.of(2026, 10, 6), 0, 20));

    assertThat(saved.getSessionId()).isEqualTo(session.getId());
    assertThat(saved.getFocusScore()).isEqualTo(4);
    assertThat(saved.getOtherDistraction()).isEqualTo("택배 도착");
    assertThat(saved.getNote()).isEqualTo("계획한 내용을 대부분 완료했다.");
    assertThat(saved.getCreatedAt()).isEqualTo(reflectionCreatedAt);
    assertThat(saved.getUpdatedAt()).isEqualTo(reflectionCreatedAt);
    assertThat(savedDistractions)
        .extracting(ReflectionDistraction::getDistractionCode)
        .containsExactlyInAnyOrder(
            FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE);
    assertThat(sessionPage.items()).hasSize(1);
    assertThat(sessionPage.items().get(0).reflection()).isEqualTo("계획한 내용을 대부분 완료했다.");
  }

  @Test
  @DisplayName("같은 집중 세션에 회고를 두 번 작성하면 FOCUS_RECORD_ALREADY_EXISTS 예외를 던진다")
  void rejectsDuplicateReflectionOnSameSession() {
    // given
    LocalDateTime now = LocalDateTime.of(2026, 10, 6, 1, 0, 0);
    User user = persistUser(now);
    FocusSession session =
        persistSession(user.getId(), "session_01J9DUP001", FocusSessionStatus.STOPPED, now);
    Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    FocusQueryService focusQueryService =
        new FocusQueryService(
            focusSessionRepository, focusRoundRepository, focusIntervalRepository, clock);
    RetrospectiveCommandService commandService =
        new RetrospectiveCommandService(
            focusReflectionRepository, reflectionDistractionRepository, clock);
    RetrospectiveFacade facade = new RetrospectiveFacade(commandService, focusQueryService);
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(user.getId(), session.getId(), 3, null, null, "첫 회고");
    facade.createReflection(command);
    entityManager.clear();

    // when
    Throwable thrown = catchThrowable(() -> facade.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_ALREADY_EXISTS));
  }

  private User persistUser(LocalDateTime createdAt) {
    User user = new User(createdAt);
    entityManager.persist(user);
    entityManager.flush();
    return user;
  }

  private FocusSession persistSession(
      String userId, String sessionId, FocusSessionStatus status, LocalDateTime startedAt) {
    FocusSession session = new FocusSession(sessionId, userId, null, 4, 1500, 300, startedAt);
    ReflectionTestUtils.setField(session, "status", status);
    ReflectionTestUtils.setField(session, "updatedAt", startedAt.plusMinutes(25));
    focusSessionRepository.saveAndFlush(session);
    return session;
  }
}
