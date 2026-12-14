package com.tomo.focus.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 집중 세션 시간 연장 요청 DTO.
 *
 * @param extensionMinute 연장 시간(분)
 */
@Schema(description = "집중 세션 시간 연장 요청")
public record FocusSessionExtensionRequest(
    @Schema(description = "연장 시간(분)", example = "5", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        @Positive
        @Max(35_791_394)
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        Integer extensionMinute) {}
