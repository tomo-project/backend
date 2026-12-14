package com.tomo.focus.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.tomo.focus.entity.FocusSessionAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * 집중 세션 상태 변경 요청 DTO.
 *
 * @param action 요청 동작
 */
@Schema(description = "집중 세션 상태 변경 요청")
public record FocusSessionStatusUpdateRequest(
    @Schema(
            description = "요청 동작: PAUSE, RESUME, STOP, COMPLETE",
            example = "PAUSE",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @JsonDeserialize(using = StrictFocusSessionActionDeserializer.class)
        FocusSessionAction action) {}
