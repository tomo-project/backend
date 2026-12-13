package com.tomo.focus.dto.request;

import com.tomo.focus.service.command.StartFocusSessionCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * 집중 세션 시작 요청 DTO.
 *
 * @param focusMinutes 집중시간(분)
 * @param breakMinutes 휴식시간(분)
 * @param repeatCount 반복 횟수
 * @param todoId 연결할 To-do ID
 */
@Schema(description = "집중 세션 시작 요청")
public record FocusSessionStartRequest(
    @Schema(description = "집중시간(분)", example = "25", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Positive
        @Max(35_791_394)
        Integer focusMinutes,
    @Schema(description = "휴식시간(분)", example = "5", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @PositiveOrZero
        @Max(35_791_394)
        Integer breakMinutes,
    @Schema(description = "반복 횟수", example = "4", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Positive
        Integer repeatCount,
    @Schema(
            description = "연결할 To-do ID",
            example = "1",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Positive
        Long todoId) {

  /**
   * 요청 DTO를 집중 세션 시작 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @return 집중 세션 시작 Command
   */
  public StartFocusSessionCommand toCommand(String userId) {
    return new StartFocusSessionCommand(userId, focusMinutes, breakMinutes, repeatCount, todoId);
  }
}
