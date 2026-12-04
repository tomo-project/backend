package com.tomo.retrospective.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tomo.common.auth.exception.AuthErrorCode;
import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.retrospective.entity.FocusDistractionCode;
import com.tomo.retrospective.entity.FocusReflection;
import com.tomo.retrospective.entity.ReflectionDistraction;
import com.tomo.retrospective.exception.FocusRecordErrorCode;
import com.tomo.retrospective.repository.FocusReflectionRepository;
import com.tomo.retrospective.repository.ReflectionDistractionRepository;
import com.tomo.retrospective.service.command.CreateFocusReflectionCommand;
import com.tomo.retrospective.service.command.UpdateFocusReflectionCommand;
import com.tomo.retrospective.service.model.FocusReflectionCreateResult;
import com.tomo.retrospective.service.model.FocusReflectionUpdateTarget;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class RetrospectiveCommandServiceTest {
  private static final String USER_ID = "user-id";
  private static final String SESSION_ID = "session_01J9ABCDEF";
  private static final Long RECORD_ID = 1L;
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-10-06T01:00:00.123456Z"), ZoneOffset.UTC);

  @Mock private FocusReflectionRepository focusReflectionRepository;
  @Mock private ReflectionDistractionRepository reflectionDistractionRepository;

  private RetrospectiveCommandService service;

  @BeforeEach
  void setUp() {
    service =
        new RetrospectiveCommandService(
            focusReflectionRepository, reflectionDistractionRepository, FIXED_CLOCK);
  }

  @Test
  @DisplayName("집중 회고와 방해요소를 UTC 시각으로 저장하고 생성된 기록 ID를 반환한다")
  void createsReflectionWithDistractions() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(
            USER_ID,
            SESSION_ID,
            4,
            List.of(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE),
            "  택배 도착  ",
            "계획한 내용을 대부분 완료했다.");
    when(focusReflectionRepository.existsBySessionId(SESSION_ID)).thenReturn(false);
    when(focusReflectionRepository.saveAndFlush(any(FocusReflection.class)))
        .thenAnswer(
            invocation -> {
              FocusReflection reflection = invocation.getArgument(0);
              ReflectionTestUtils.setField(reflection, "id", 1L);
              return reflection;
            });

    // when
    FocusReflectionCreateResult result = service.createReflection(command);

    // then
    assertThat(result.recordId()).isEqualTo(1L);
    ArgumentCaptor<FocusReflection> reflectionCaptor =
        ArgumentCaptor.forClass(FocusReflection.class);
    verify(focusReflectionRepository).saveAndFlush(reflectionCaptor.capture());
    FocusReflection savedReflection = reflectionCaptor.getValue();
    assertThat(savedReflection.getSessionId()).isEqualTo(SESSION_ID);
    assertThat(savedReflection.getFocusScore()).isEqualTo(4);
    assertThat(savedReflection.getOtherDistraction()).isEqualTo("택배 도착");
    assertThat(savedReflection.getNote()).isEqualTo("계획한 내용을 대부분 완료했다.");
    assertThat(savedReflection.getCreatedAt())
        .isEqualTo(LocalDateTime.of(2026, 10, 6, 1, 0, 0, 123_456_000));
    assertThat(savedReflection.getUpdatedAt()).isEqualTo(savedReflection.getCreatedAt());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ReflectionDistraction>> distractionsCaptor =
        ArgumentCaptor.forClass(List.class);
    verify(reflectionDistractionRepository).saveAllAndFlush(distractionsCaptor.capture());
    assertThat(distractionsCaptor.getValue())
        .extracting(
            ReflectionDistraction::getFocusReflectionId, ReflectionDistraction::getDistractionCode)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(1L, FocusDistractionCode.SMARTPHONE_SNS),
            org.assertj.core.groups.Tuple.tuple(1L, FocusDistractionCode.FATIGUE));
  }

  @Test
  @DisplayName("선택 필드가 없거나 공백이면 null로 정규화하고 방해요소 저장소를 호출하지 않는다")
  void normalizesBlankOptionalTextsAndSkipsEmptyDistractions() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 5, List.of(), "   ", "");
    when(focusReflectionRepository.existsBySessionId(SESSION_ID)).thenReturn(false);
    when(focusReflectionRepository.saveAndFlush(any(FocusReflection.class)))
        .thenAnswer(
            invocation -> {
              FocusReflection reflection = invocation.getArgument(0);
              ReflectionTestUtils.setField(reflection, "id", 7L);
              return reflection;
            });

    // when
    FocusReflectionCreateResult result = service.createReflection(command);

    // then
    assertThat(result.recordId()).isEqualTo(7L);
    ArgumentCaptor<FocusReflection> reflectionCaptor =
        ArgumentCaptor.forClass(FocusReflection.class);
    verify(focusReflectionRepository).saveAndFlush(reflectionCaptor.capture());
    assertThat(reflectionCaptor.getValue().getOtherDistraction()).isNull();
    assertThat(reflectionCaptor.getValue().getNote()).isNull();
    verifyNoInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName("이미 회고가 존재하는 세션이면 FOCUS_RECORD_ALREADY_EXISTS 예외를 던진다")
  void rejectsDuplicateReflectionBeforeSave() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 4, null, null, null);
    when(focusReflectionRepository.existsBySessionId(SESSION_ID)).thenReturn(true);

    // when
    Throwable thrown = catchThrowable(() -> service.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_ALREADY_EXISTS));
    verifyNoInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName("동시 작성으로 유니크 제약 충돌이 발생하면 FOCUS_RECORD_ALREADY_EXISTS 예외를 던진다")
  void convertsConcurrentDuplicateInsertToAlreadyExists() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(
            USER_ID, SESSION_ID, 3, List.of(FocusDistractionCode.NOISE), null, null);
    when(focusReflectionRepository.existsBySessionId(SESSION_ID)).thenReturn(false);
    when(focusReflectionRepository.saveAndFlush(any(FocusReflection.class)))
        .thenThrow(new DataIntegrityViolationException("Duplicate entry"));

    // when
    Throwable thrown = catchThrowable(() -> service.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_ALREADY_EXISTS));
    verifyNoInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName("userId가 비어 있으면 INVALID_ACCESS_TOKEN 예외를 던진다")
  void rejectsBlankUserId() {
    // given
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(" ", SESSION_ID, 4, null, null, null);

    // when
    Throwable thrown = catchThrowable(() -> service.createReflection(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(AuthErrorCode.INVALID_ACCESS_TOKEN));
    verifyNoInteractions(focusReflectionRepository, reflectionDistractionRepository);
  }

  @Test
  @DisplayName("focusScore가 1 미만 또는 5 초과이면 INVALID_REQUEST 예외를 던진다")
  void rejectsOutOfRangeFocusScore() {
    // given
    CreateFocusReflectionCommand lowScoreCommand =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 0, null, null, null);
    CreateFocusReflectionCommand highScoreCommand =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 6, null, null, null);

    // when
    Throwable lowThrown = catchThrowable(() -> service.createReflection(lowScoreCommand));
    Throwable highThrown = catchThrowable(() -> service.createReflection(highScoreCommand));

    // then
    assertThat(lowThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    assertThat(highThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusReflectionRepository, reflectionDistractionRepository);
  }

  @Test
  @DisplayName("distractions에 중복 값이나 null이 포함되면 INVALID_REQUEST 예외를 던진다")
  void rejectsDuplicateOrNullDistractions() {
    // given
    CreateFocusReflectionCommand duplicateCommand =
        new CreateFocusReflectionCommand(
            USER_ID,
            SESSION_ID,
            4,
            List.of(FocusDistractionCode.FATIGUE, FocusDistractionCode.FATIGUE),
            null,
            null);
    CreateFocusReflectionCommand nullElementCommand =
        new CreateFocusReflectionCommand(
            USER_ID, SESSION_ID, 4, Arrays.asList(FocusDistractionCode.FATIGUE, null), null, null);

    // when
    Throwable duplicateThrown = catchThrowable(() -> service.createReflection(duplicateCommand));
    Throwable nullElementThrown =
        catchThrowable(() -> service.createReflection(nullElementCommand));

    // then
    assertThat(duplicateThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    assertThat(nullElementThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusReflectionRepository, reflectionDistractionRepository);
  }

  @Test
  @DisplayName("otherDistraction 또는 note가 500자를 초과하면 INVALID_REQUEST 예외를 던진다")
  void rejectsTooLongOptionalTexts() {
    // given
    String tooLongText = "가".repeat(501);
    CreateFocusReflectionCommand longOtherCommand =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 4, null, tooLongText, null);
    CreateFocusReflectionCommand longNoteCommand =
        new CreateFocusReflectionCommand(USER_ID, SESSION_ID, 4, null, null, tooLongText);

    // when
    Throwable otherThrown = catchThrowable(() -> service.createReflection(longOtherCommand));
    Throwable noteThrown = catchThrowable(() -> service.createReflection(longNoteCommand));

    // then
    assertThat(otherThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    assertThat(noteThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(focusReflectionRepository, reflectionDistractionRepository);
  }

  @Test
  @DisplayName("otherDistraction과 note가 정확히 500자이면 정상 저장한다")
  void acceptsMaxLengthOptionalTexts() {
    // given
    String maxLengthText = "가".repeat(500);
    CreateFocusReflectionCommand command =
        new CreateFocusReflectionCommand(
            USER_ID,
            SESSION_ID,
            1,
            List.of(FocusDistractionCode.OTHER),
            maxLengthText,
            maxLengthText);
    when(focusReflectionRepository.existsBySessionId(SESSION_ID)).thenReturn(false);
    when(focusReflectionRepository.saveAndFlush(any(FocusReflection.class)))
        .thenAnswer(
            invocation -> {
              FocusReflection reflection = invocation.getArgument(0);
              ReflectionTestUtils.setField(reflection, "id", 10L);
              return reflection;
            });

    // when
    FocusReflectionCreateResult result = service.createReflection(command);

    // then
    assertThat(result.recordId()).isEqualTo(10L);
    verify(reflectionDistractionRepository).saveAllAndFlush(anyList());
  }

  @Test
  @DisplayName("수정 대상 집중 회고를 조회해 스냅샷을 반환한다")
  void loadsReflectionTargetForUpdate() {
    // given
    LocalDateTime updatedAt = LocalDateTime.of(2026, 10, 6, 0, 30, 0);
    FocusReflection reflection = new FocusReflection(SESSION_ID, 4, "택배 도착", "초기 회고", updatedAt);
    ReflectionTestUtils.setField(reflection, "id", RECORD_ID);
    when(focusReflectionRepository.findById(RECORD_ID)).thenReturn(Optional.of(reflection));

    // when
    FocusReflectionUpdateTarget target = service.getReflectionForUpdate(RECORD_ID);

    // then
    assertThat(target)
        .isEqualTo(
            new FocusReflectionUpdateTarget(RECORD_ID, SESSION_ID, 4, "택배 도착", "초기 회고", updatedAt));
  }

  @Test
  @DisplayName("수정 대상 집중 회고가 없으면 FOCUS_RECORD_NOT_FOUND 예외를 던진다")
  void throwsNotFoundWhenReflectionMissingForUpdate() {
    // given
    when(focusReflectionRepository.findById(RECORD_ID)).thenReturn(Optional.empty());

    // when
    Throwable thrown = catchThrowable(() -> service.getReflectionForUpdate(RECORD_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_NOT_FOUND));
  }

  @Test
  @DisplayName("집중 회고 부분 수정 시 명시된 필드만 갱신하고 생략된 필드와 방해요소는 유지한다")
  void updatesOnlyProvidedFieldsAndKeepsOmittedFields() {
    // given
    LocalDateTime previousUpdatedAt = LocalDateTime.of(2026, 10, 6, 0, 30, 0);
    LocalDateTime expectedUpdatedAt = LocalDateTime.of(2026, 10, 6, 1, 0, 0, 123_456_000);
    FocusReflectionUpdateTarget existing =
        new FocusReflectionUpdateTarget(
            RECORD_ID, SESSION_ID, 3, "기존 방해", "기존 회고", previousUpdatedAt);
    UpdateFocusReflectionCommand command =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            5,
            null,
            null,
            "  수정된 회고  ",
            Set.of(
                UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
                UpdateFocusReflectionCommand.Field.NOTE));
    when(focusReflectionRepository.updateReflection(
            RECORD_ID, previousUpdatedAt, (byte) 5, "기존 방해", "수정된 회고", expectedUpdatedAt))
        .thenReturn(1);

    // when
    service.updateReflection(command, existing);

    // then
    verify(focusReflectionRepository)
        .updateReflection(
            RECORD_ID, previousUpdatedAt, (byte) 5, "기존 방해", "수정된 회고", expectedUpdatedAt);
    verifyNoInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName("방해요소와 선택 텍스트를 모두 수정하면 기존 방해요소를 교체하고 수정 시각을 갱신한다")
  void replacesDistractionsAndNormalizesOptionalFieldsOnUpdate() {
    // given
    LocalDateTime previousUpdatedAt = LocalDateTime.of(2026, 10, 6, 1, 0, 0, 123_456_000);
    LocalDateTime expectedUpdatedAt = previousUpdatedAt.plusNanos(1000L);
    FocusReflectionUpdateTarget existing =
        new FocusReflectionUpdateTarget(
            RECORD_ID, SESSION_ID, 3, "기존 방해", "기존 회고", previousUpdatedAt);
    UpdateFocusReflectionCommand command =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            4,
            List.of(FocusDistractionCode.SMARTPHONE_SNS, FocusDistractionCode.FATIGUE),
            "   ",
            null,
            Set.of(
                UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
                UpdateFocusReflectionCommand.Field.DISTRACTIONS,
                UpdateFocusReflectionCommand.Field.OTHER_DISTRACTION,
                UpdateFocusReflectionCommand.Field.NOTE));
    when(focusReflectionRepository.updateReflection(
            RECORD_ID, previousUpdatedAt, (byte) 4, null, null, expectedUpdatedAt))
        .thenReturn(1);

    // when
    service.updateReflection(command, existing);

    // then
    verify(focusReflectionRepository)
        .updateReflection(RECORD_ID, previousUpdatedAt, (byte) 4, null, null, expectedUpdatedAt);
    verify(reflectionDistractionRepository).deleteAllByFocusReflectionId(RECORD_ID);
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ReflectionDistraction>> distractionsCaptor =
        ArgumentCaptor.forClass(List.class);
    verify(reflectionDistractionRepository).saveAllAndFlush(distractionsCaptor.capture());
    assertThat(distractionsCaptor.getValue())
        .extracting(
            ReflectionDistraction::getFocusReflectionId, ReflectionDistraction::getDistractionCode)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(RECORD_ID, FocusDistractionCode.SMARTPHONE_SNS),
            org.assertj.core.groups.Tuple.tuple(RECORD_ID, FocusDistractionCode.FATIGUE));
  }

  @Test
  @DisplayName("distractions를 null 또는 빈 목록으로 명시하면 기존 방해요소만 삭제한다")
  void clearsDistractionsWhenProvidedAsNullOrEmpty() {
    // given
    LocalDateTime previousUpdatedAt = LocalDateTime.of(2026, 10, 6, 0, 30, 0);
    LocalDateTime expectedUpdatedAt = LocalDateTime.of(2026, 10, 6, 1, 0, 0, 123_456_000);
    FocusReflectionUpdateTarget existing =
        new FocusReflectionUpdateTarget(
            RECORD_ID, SESSION_ID, 4, "택배 도착", "기존 회고", previousUpdatedAt);
    UpdateFocusReflectionCommand command =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            null,
            null,
            null,
            null,
            Set.of(UpdateFocusReflectionCommand.Field.DISTRACTIONS));
    when(focusReflectionRepository.updateReflection(
            RECORD_ID, previousUpdatedAt, (byte) 4, "택배 도착", "기존 회고", expectedUpdatedAt))
        .thenReturn(1);

    // when
    service.updateReflection(command, existing);

    // then
    verify(reflectionDistractionRepository).deleteAllByFocusReflectionId(RECORD_ID);
    verifyNoMoreInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName("수정 시 updated_at 조건이 일치하지 않거나 제약 조건 충돌이 발생하면 FOCUS_RECORD_UPDATE_CONFLICT 예외를 던진다")
  void throwsConflictWhenConcurrentUpdateOccurs() {
    // given
    LocalDateTime previousUpdatedAt = LocalDateTime.of(2026, 10, 6, 0, 30, 0);
    FocusReflectionUpdateTarget existing =
        new FocusReflectionUpdateTarget(
            RECORD_ID, SESSION_ID, 4, "택배 도착", "기존 회고", previousUpdatedAt);
    UpdateFocusReflectionCommand command =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            5,
            List.of(FocusDistractionCode.NOISE),
            null,
            null,
            Set.of(
                UpdateFocusReflectionCommand.Field.FOCUS_SCORE,
                UpdateFocusReflectionCommand.Field.DISTRACTIONS));
    when(focusReflectionRepository.updateReflection(
            eq(RECORD_ID), eq(previousUpdatedAt), anyByte(), any(), any(), any()))
        .thenReturn(0)
        .thenThrow(new DataIntegrityViolationException("Concurrent update"));

    // when
    Throwable staleThrown = catchThrowable(() -> service.updateReflection(command, existing));
    Throwable integrityThrown = catchThrowable(() -> service.updateReflection(command, existing));

    // then
    assertThat(staleThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_CONFLICT));
    assertThat(integrityThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(FocusRecordErrorCode.FOCUS_RECORD_UPDATE_CONFLICT));
    verifyNoInteractions(reflectionDistractionRepository);
  }

  @Test
  @DisplayName(
      "수정 요청이 비어 있거나 recordId·focusScore·distractions·텍스트 길이가 잘못되면 INVALID_REQUEST 예외를 던진다")
  void validatesUpdateCommandConstraints() {
    // given
    UpdateFocusReflectionCommand emptyCommand =
        new UpdateFocusReflectionCommand(USER_ID, RECORD_ID, null, null, null, null, Set.of());
    UpdateFocusReflectionCommand invalidRecordIdCommand =
        new UpdateFocusReflectionCommand(
            USER_ID,
            0L,
            4,
            null,
            null,
            null,
            Set.of(UpdateFocusReflectionCommand.Field.FOCUS_SCORE));
    UpdateFocusReflectionCommand nullScoreCommand =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            null,
            null,
            null,
            null,
            Set.of(UpdateFocusReflectionCommand.Field.FOCUS_SCORE));
    UpdateFocusReflectionCommand outOfRangeScoreCommand =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            6,
            null,
            null,
            null,
            Set.of(UpdateFocusReflectionCommand.Field.FOCUS_SCORE));
    UpdateFocusReflectionCommand duplicateDistractionsCommand =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            null,
            List.of(FocusDistractionCode.FATIGUE, FocusDistractionCode.FATIGUE),
            null,
            null,
            Set.of(UpdateFocusReflectionCommand.Field.DISTRACTIONS));
    UpdateFocusReflectionCommand tooLongNoteCommand =
        new UpdateFocusReflectionCommand(
            USER_ID,
            RECORD_ID,
            null,
            null,
            null,
            "가".repeat(501),
            Set.of(UpdateFocusReflectionCommand.Field.NOTE));

    // when
    List<Throwable> throwables =
        List.of(
            catchThrowable(() -> RetrospectiveCommandService.validateUpdateCommand(emptyCommand)),
            catchThrowable(
                () -> RetrospectiveCommandService.validateUpdateCommand(invalidRecordIdCommand)),
            catchThrowable(
                () -> RetrospectiveCommandService.validateUpdateCommand(nullScoreCommand)),
            catchThrowable(
                () -> RetrospectiveCommandService.validateUpdateCommand(outOfRangeScoreCommand)),
            catchThrowable(
                () ->
                    RetrospectiveCommandService.validateUpdateCommand(
                        duplicateDistractionsCommand)),
            catchThrowable(
                () -> RetrospectiveCommandService.validateUpdateCommand(tooLongNoteCommand)));

    // then
    for (Throwable thrown : throwables) {
      assertThat(thrown)
          .isInstanceOfSatisfying(
              BusinessException.class,
              exception ->
                  assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    }
  }
}
