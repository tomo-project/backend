package com.tomo.todo.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.when;

import com.tomo.common.exception.BusinessException;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.exception.TodoErrorCode;
import com.tomo.todo.service.model.TodoDetailResult;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TodoQueryServiceTest {
  private static final String USER_ID = "user-id";
  private static final Long TODO_ID = 1L;

  @Mock private TodoAccessService todoAccessService;

  private TodoQueryService service;

  @BeforeEach
  void setUp() {
    service = new TodoQueryService(todoAccessService);
  }

  @Test
  @DisplayName("본인 소유의 삭제되지 않은 To-do 상세 정보를 조회하면 UTC 알림 시각과 완료 여부를 포함해 반환한다")
  void returnsTodoDetail() {
    // given
    Todo todo =
        Todo.create(
            USER_ID,
            "자료구조 2장 학습",
            "전공",
            TodoPriority.HIGH,
            LocalDate.of(2026, 10, 6),
            60,
            LocalDateTime.of(2026, 10, 6, 9, 0, 0),
            LocalDateTime.of(2026, 10, 1, 0, 0, 0));
    when(todoAccessService.getOwnedTodo(USER_ID, TODO_ID)).thenReturn(todo);

    // when
    TodoDetailResult result = service.getTodoDetail(USER_ID, TODO_ID);

    // then
    assertThat(result.title()).isEqualTo("자료구조 2장 학습");
    assertThat(result.category()).isEqualTo("전공");
    assertThat(result.priority()).isEqualTo(TodoPriority.HIGH);
    assertThat(result.estimatedMinutes()).isEqualTo(60);
    assertThat(result.dueDate()).isEqualTo(LocalDate.of(2026, 10, 6));
    assertThat(result.reminderAt())
        .isEqualTo(OffsetDateTime.of(2026, 10, 6, 9, 0, 0, 0, ZoneOffset.UTC));
    assertThat(result.completed()).isFalse();
  }

  @Test
  @DisplayName("알림 시각이 없는 To-do는 reminderAt을 null로 반환한다")
  void returnsTodoDetailWithNullReminder() {
    // given
    Todo todo =
        Todo.create(
            USER_ID,
            "자료구조 2장 학습",
            "전공",
            TodoPriority.MEDIUM,
            LocalDate.of(2026, 10, 6),
            30,
            null,
            LocalDateTime.of(2026, 10, 1, 0, 0, 0));
    when(todoAccessService.getOwnedTodo(USER_ID, TODO_ID)).thenReturn(todo);

    // when
    TodoDetailResult result = service.getTodoDetail(USER_ID, TODO_ID);

    // then
    assertThat(result.reminderAt()).isNull();
    assertThat(result.completed()).isFalse();
  }

  @Test
  @DisplayName("접근 검증 서비스에서 예외가 발생하면 그대로 전파한다")
  void propagatesAccessException() {
    // given
    when(todoAccessService.getOwnedTodo(USER_ID, TODO_ID))
        .thenThrow(new BusinessException(TodoErrorCode.TODO_VIEW_FORBIDDEN));

    // when
    Throwable thrown = catchThrowable(() -> service.getTodoDetail(USER_ID, TODO_ID));

    // then
    assertThat(thrown)
        .isInstanceOfSatisfying(
            BusinessException.class,
            exception ->
                assertThat(exception.getErrorCode()).isEqualTo(TodoErrorCode.TODO_VIEW_FORBIDDEN));
  }
}
