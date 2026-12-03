package com.tomo.todo.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomo.todo.entity.TodoPriority;
import com.tomo.todo.service.command.UpdateTodoCommand;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TodoTextValidationTest {
  @ParameterizedTest
  @CsvSource({"200,100,true", "201,100,false", "200,101,false"})
  @DisplayName("생성·수정 DTO는 이모지의 코드 포인트 수로 제목과 카테고리 길이를 검증한다")
  void validatesCodePointLength(int titleLength, int categoryLength, boolean valid) {
    // given
    String title = "😀".repeat(titleLength);
    String category = "📚".repeat(categoryLength);
    TodoCreateRequest create =
        new TodoCreateRequest(
            title, category, TodoPriority.HIGH, LocalDate.of(2026, 11, 30), 1, null);
    TodoUpdateRequest update =
        new TodoUpdateRequest(
            title,
            category,
            null,
            null,
            null,
            null,
            Set.of(UpdateTodoCommand.Field.TITLE, UpdateTodoCommand.Field.CATEGORY));

    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
      Validator validator = factory.getValidator();
      // when
      boolean createValid = validator.validate(create).isEmpty();
      boolean updateValid = validator.validate(update).isEmpty();

      // then
      assertThat(createValid).isEqualTo(valid);
      assertThat(updateValid).isEqualTo(valid);
    }
  }
}
