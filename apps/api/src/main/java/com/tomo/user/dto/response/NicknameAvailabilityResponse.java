package com.tomo.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 닉네임 중복 조회 응답.
 *
 * @param isAvailable 조회 시점에 닉네임 사용이 가능하면 true
 */
@Schema(description = "닉네임 중복 확인 결과")
public record NicknameAvailabilityResponse(
    @Schema(
            description =
                """
                조회 시점의 닉네임 사용 가능 여부
                - 사용 가능하면 `true`, 이미 사용 중이면 `false`
                - 조회 결과만으로 최종 등록 성공을 보장하지 않음
                """,
            example = "true",
            requiredMode = Schema.RequiredMode.REQUIRED)
        boolean isAvailable) {}
