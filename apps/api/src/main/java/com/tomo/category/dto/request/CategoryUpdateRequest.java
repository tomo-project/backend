package com.tomo.category.dto.request;

import com.tomo.category.service.command.UpdateCategoryCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * 카테고리 수정 요청 DTO.
 *
 * @param name 변경할 공부 카테고리 이름
 */
@Schema(description = "카테고리 수정 요청")
public record CategoryUpdateRequest(
    @Schema(
            description = "공부 카테고리 (앞뒤 공백 불가, 1~100자)",
            example = "전공",
            maxLength = 100,
            requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @CodePointLength(max = 100)
        String name) {

  /**
   * 요청 DTO를 카테고리 수정 Command로 변환한다.
   *
   * @param userId 인증된 사용자 ID
   * @param categoryId 수정할 카테고리 ID
   * @return 카테고리 수정 Command
   */
  public UpdateCategoryCommand toCommand(String userId, Long categoryId) {
    return new UpdateCategoryCommand(userId, categoryId, name);
  }
}
