package com.tomo.todo.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.exception.TodoErrorCode;
import com.tomo.todo.repository.TodoRepository;
import com.tomo.todo.service.command.CreateTodoCommand;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class TodoCommandServiceTest {
  private static final String USER_ID = "user-id";
  private static final LocalDate DUE_DATE = LocalDate.of(2026, 10, 6);

  @Mock private TodoRepository todoRepository;

  private TodoCommandService service;

  @BeforeEach
  void setUp() {
    service = new TodoCommandService(todoRepository);
  }

  @Test
  @DisplayName("필수 정보와 알림 시각이 유효하면 알림 시각을 UTC로 변환해 저장한다")
  void createsTodoWithUtcReminder() {
    // given
    OffsetDateTime kstReminder = OffsetDateTime.of(2026, 10, 6, 18, 0, 0, 0, ZoneOffset.ofHours(9));
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "자료구조 2장 학습", "전공", TodoPriority.HIGH, DUE_DATE, 60, kstReminder);

    // when
    service.createTodo(command);

    // then
    ArgumentCaptor<Todo> captor = ArgumentCaptor.forClass(Todo.class);
    verify(todoRepository).saveAndFlush(captor.capture());
    Todo saved = captor.getValue();
    assertThat(saved.getUserId()).isEqualTo(USER_ID);
    assertThat(saved.getTitle()).isEqualTo("자료구조 2장 학습");
    assertThat(saved.getCategoryName()).isEqualTo("전공");
    assertThat(saved.getPriority()).isEqualTo(TodoPriority.HIGH);
    assertThat(saved.getDueDate()).isEqualTo(DUE_DATE);
    assertThat(saved.getEstimatedMinutes()).isEqualTo(60);
    assertThat(saved.getReminderAt()).isEqualTo(LocalDateTime.of(2026, 10, 6, 9, 0, 0));
    assertThat(saved.getCompletedAt()).isNull();
    assertThat(saved.getDeletedAt()).isNull();
    assertThat(saved.getCreatedAt()).isNotNull();
    assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());
  }

  @Test
  @DisplayName("선택 항목인 알림 시각이 null이어도 To-do를 저장한다")
  void createsTodoWithoutReminder() {
    // given
    CreateTodoCommand command =
        new CreateTodoCommand(USER_ID, "자료구조 2장 학습", "전공", TodoPriority.MEDIUM, DUE_DATE, 30, null);

    // when
    service.createTodo(command);

    // then
    ArgumentCaptor<Todo> captor = ArgumentCaptor.forClass(Todo.class);
    verify(todoRepository).saveAndFlush(captor.capture());
    Todo saved = captor.getValue();
    assertThat(saved.getReminderAt()).isNull();
    assertThat(saved.getPriority()).isEqualTo(TodoPriority.MEDIUM);
  }

  @Test
  @DisplayName("유니코드 보조 문자 기준 제목 200자·카테고리 100자 경계값이면 저장한다")
  void createsTodoAtMaxCodePointLength() {
    // given
    String maxTitle = "👑".repeat(200);
    String maxCategory = "📚".repeat(100);
    CreateTodoCommand command =
        new CreateTodoCommand(USER_ID, maxTitle, maxCategory, TodoPriority.LOW, DUE_DATE, 1, null);

    // when
    service.createTodo(command);

    // then
    ArgumentCaptor<Todo> captor = ArgumentCaptor.forClass(Todo.class);
    verify(todoRepository).saveAndFlush(captor.capture());
    Todo saved = captor.getValue();
    assertThat(saved.getTitle()).isEqualTo(maxTitle);
    assertThat(saved.getCategoryName()).isEqualTo(maxCategory);
    assertThat(saved.getEstimatedMinutes()).isEqualTo(1);
  }

  @Test
  @DisplayName("제목이 null이면 INVALID_REQUEST를 던진다")
  void rejectsNullTitle() {
    // given
    CreateTodoCommand command =
        new CreateTodoCommand(USER_ID, null, "전공", TodoPriority.HIGH, DUE_DATE, 60, null);

    // when
    Throwable thrown = catchThrowable(() -> service.createTodo(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(todoRepository);
  }

  @Test
  @DisplayName("제목에 앞뒤 공백이나 줄 바꿈 없는 공백이 포함되면 INVALID_REQUEST를 던진다")
  void rejectsTitleWithSurroundingOrNonBreakingSpaces() {
    // given
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "\u00A0자료구조 2장 학습", "전공", TodoPriority.HIGH, DUE_DATE, 60, null);

    // when
    Throwable thrown = catchThrowable(() -> service.createTodo(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(todoRepository);
  }

  @Test
  @DisplayName("제목이 200자를 초과하면 INVALID_REQUEST를 던진다")
  void rejectsTitleExceedingMaxLength() {
    // given
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "가".repeat(201), "전공", TodoPriority.HIGH, DUE_DATE, 60, null);

    // when
    Throwable thrown = catchThrowable(() -> service.createTodo(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(todoRepository);
  }

  @Test
  @DisplayName("카테고리가 공백이거나 100자를 초과하면 INVALID_REQUEST를 던진다")
  void rejectsInvalidCategory() {
    // given
    CreateTodoCommand command =
        new CreateTodoCommand(
            USER_ID, "자료구조", "가".repeat(101), TodoPriority.HIGH, DUE_DATE, 60, null);

    // when
    Throwable thrown = catchThrowable(() -> service.createTodo(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(todoRepository);
  }

  @Test
  @DisplayName("우선순위나 마감일이 null이면 INVALID_REQUEST를 던진다")
  void rejectsNullPriorityOrDueDate() {
    // given
    CreateTodoCommand nullPriorityCommand =
        new CreateTodoCommand(USER_ID, "자료구조", "전공", null, DUE_DATE, 60, null);
    CreateTodoCommand nullDueDateCommand =
        new CreateTodoCommand(USER_ID, "자료구조", "전공", TodoPriority.HIGH, null, 60, null);

    // when
    Throwable priorityThrown = catchThrowable(() -> service.createTodo(nullPriorityCommand));
    Throwable dueDateThrown = catchThrowable(() -> service.createTodo(nullDueDateCommand));

    // then
    assertThat(priorityThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    assertThat(dueDateThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(todoRepository);
  }

  @Test
  @DisplayName("예상 학습시간이 null이거나 0 이하이면 INVALID_REQUEST를 던진다")
  void rejectsNullOrNonPositiveEstimatedMinutes() {
    // given
    CreateTodoCommand nullEstimateCommand =
        new CreateTodoCommand(USER_ID, "자료구조", "전공", TodoPriority.HIGH, DUE_DATE, null, null);
    CreateTodoCommand zeroEstimateCommand =
        new CreateTodoCommand(USER_ID, "자료구조", "전공", TodoPriority.HIGH, DUE_DATE, 0, null);

    // when
    Throwable nullThrown = catchThrowable(() -> service.createTodo(nullEstimateCommand));
    Throwable zeroThrown = catchThrowable(() -> service.createTodo(zeroEstimateCommand));

    // then
    assertThat(nullThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    assertThat(zeroThrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_REQUEST));
    verifyNoInteractions(todoRepository);
  }

  @Test
  @DisplayName("동시 요청으로 DB 무결성 제약 충돌이 발생하면 CONCURRENT_REQUEST_CONFLICT를 던진다")
  void translatesDataIntegrityViolationToConcurrentConflict() {
    // given
    CreateTodoCommand command =
        new CreateTodoCommand(USER_ID, "자료구조", "전공", TodoPriority.HIGH, DUE_DATE, 60, null);
    when(todoRepository.saveAndFlush(any(Todo.class)))
        .thenThrow(new DataIntegrityViolationException("Duplicate entry"));

    // when
    Throwable thrown = catchThrowable(() -> service.createTodo(command));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode())
                    .isEqualTo(TodoErrorCode.CONCURRENT_REQUEST_CONFLICT));
  }
}
