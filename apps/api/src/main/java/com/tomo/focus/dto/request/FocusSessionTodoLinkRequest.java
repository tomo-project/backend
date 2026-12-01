package com.tomo.focus.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 집중 세션에 To-do를 연결하는 요청 DTO.
 *
 * @param todoId 연결할 To-do ID
 */
@Schema(description = "집중 세션 To-do 연결 요청")
public record FocusSessionTodoLinkRequest(
    @Schema(
            description = "연결할 To-do ID",
            example = "1",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Positive
        Long todoId) {}
