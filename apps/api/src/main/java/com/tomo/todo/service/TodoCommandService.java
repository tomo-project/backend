package com.tomo.todo.service;

import com.tomo.common.exception.BusinessException;
import com.tomo.common.exception.CommonErrorCode;
import com.tomo.todo.entity.Todo;
import com.tomo.todo.exception.TodoErrorCode;
import com.tomo.todo.repository.TodoRepository;
import com.tomo.todo.service.command.CreateTodoCommand;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** To-do 생성·수정을 수행한다. */
@Service
public class TodoCommandService {
  private static final Logger LOG = LoggerFactory.getLogger(TodoCommandService.class);

  /** To-do 제목 최대 길이. */
  public static final int MAX_TITLE_LENGTH = 200;

  /** 공부 카테고리 이름 최대 길이. */
  public static final int MAX_CATEGORY_NAME_LENGTH = 100;

  private final TodoRepository todoRepository;

  /**
   * To-do 저장소를 주입받는다.
   *
   * @param todoRepository To-do 저장소
   */
  public TodoCommandService(TodoRepository todoRepository) {
    this.todoRepository = todoRepository;
  }

  /**
   * 사용자 소유의 To-do를 생성한다.
   *
   * @param command To-do 생성 입력 값
   * @throws BusinessException 입력값이 유효하지 않거나 동시 요청 충돌이 발생한 경우
   */
  @Transactional
  public void createTodo(CreateTodoCommand command) {
    validateCreateCommand(command);

    LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    LocalDateTime utcReminderAt =
        command.reminderAt() == null
            ? null
            : command
                .reminderAt()
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MICROS);

    Todo todo =
        Todo.create(
            command.userId(),
            command.title(),
            command.category(),
            command.priority(),
            command.dueDate(),
            command.estimatedMinutes(),
            utcReminderAt,
            createdAt);

    try {
      todoRepository.saveAndFlush(todo);
    } catch (DataIntegrityViolationException exception) {
      LOG.debug("To-do 생성 동시 요청 충돌 발생");
      throw new BusinessException(TodoErrorCode.CONCURRENT_REQUEST_CONFLICT);
    }
  }

  /**
   * To-do 생성 요청 값이 유효성 검증 조건을 충족하는지 확인한다.
   *
   * @param command 검증할 To-do 생성 Command
   * @throws BusinessException 필수 필드가 누락되었거나 형식·도메인 조건을 위반한 경우
   */
  public static void validateCreateCommand(CreateTodoCommand command) {
    if (command == null
        || !isValidText(command.title(), MAX_TITLE_LENGTH)
        || !isValidText(command.category(), MAX_CATEGORY_NAME_LENGTH)
        || command.priority() == null
        || command.dueDate() == null
        || command.estimatedMinutes() == null
        || command.estimatedMinutes() <= 0) {
      LOG.debug("To-do 생성 요청 유효성 검증 실패");
      throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
    }
  }

  private static boolean isValidText(String text, int maxLength) {
    if (text == null
        || text.isBlank()
        || !text.equals(text.strip())
        || text.codePointCount(0, text.length()) > maxLength) {
      return false;
    }

    int firstCodePoint = text.codePointAt(0);
    int lastCodePoint = text.codePointBefore(text.length());
    return !isWhitespaceOrSpaceSeparator(firstCodePoint)
        && !isWhitespaceOrSpaceSeparator(lastCodePoint)
        && text.codePoints().anyMatch(codePoint -> !isWhitespaceOrSpaceSeparator(codePoint));
  }

  private static boolean isWhitespaceOrSpaceSeparator(int codePoint) {
    return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
  }
}
