package com.tomo.retrospective.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.Schema;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FocusReflectionUpdateRequestSchemaTest {
  @Test
  @DisplayName("집중 회고 수정 요청 OpenAPI 스키마는 모든 필드의 한국어 설명을 포함하고 writeOnly를 붙이지 않는다")
  void generatesKoreanDescriptionsWithoutWriteOnly() {
    // given
    ModelConverters converters = ModelConverters.getInstance();

    // when
    Map<String, Schema> schemas = converters.readAll(FocusReflectionUpdateRequest.class);
    Schema<?> requestSchema = schemas.get("FocusReflectionUpdateRequest");

    // then
    assertThat(requestSchema).isNotNull();
    Map<String, Schema> properties = requestSchema.getProperties();
    assertThat(properties)
        .containsOnlyKeys("focusScore", "distractions", "otherDistraction", "note");
    assertThat(properties.get("focusScore").getDescription()).isEqualTo("집중도 점수(1~5, 선택)");
    assertThat(properties.get("distractions").getDescription())
        .contains("선택한 방해요소(선택, null 또는 빈 배열 명시 시 초기화)");
    assertThat(properties.get("otherDistraction").getDescription())
        .isEqualTo("기타 방해요소(선택, 최대 500자, null 또는 공백 명시 시 초기화)");
    assertThat(properties.get("note").getDescription())
        .isEqualTo("한 줄 회고(선택, 최대 500자, null 또는 공백 명시 시 초기화)");
    properties.values().forEach(property -> assertThat(property.getWriteOnly()).isNull());
  }
}
