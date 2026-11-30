package com.tomo.todo.dto.request;

import com.tomo.todo.service.command.UpdateTodoCompletionCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * To-do 완료 상태 변경 요청 DTO.
 *
 * @param isCompleted 완료 여부
 */
@Schema(description = "To-do 완료 상태 변경 요청")
public record TodoCompletionUpdateRequest(
    @Schema(
            description = "완료 여부 (true: 완료, false: 미완료)",
            example = "true",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        Boolean isCompleted) {

  /**
   * 요청 DTO를 To-do 완료 상태 변경 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @param todoId 상태를 변경할 To-do ID
   * @return To-do 완료 상태 변경 Command
   */
  public UpdateTodoCompletionCommand toCommand(String userId, Long todoId) {
    return new UpdateTodoCompletionCommand(userId, todoId, isCompleted);
  }
}
