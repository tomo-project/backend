package com.tomo.todo.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.Schema;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TodoUpdateRequestSchemaTest {
  @Test
  @DisplayName("To-do 수정 요청 OpenAPI 스키마는 모든 필드의 한국어 설명을 포함하고 writeOnly를 붙이지 않는다")
  void generatesKoreanDescriptionsWithoutWriteOnly() {
    // given
    ModelConverters converters = ModelConverters.getInstance();

    // when
    Map<String, Schema> schemas = converters.readAll(TodoUpdateRequest.class);
    Schema<?> requestSchema = schemas.get("TodoUpdateRequest");

    // then
    assertThat(requestSchema).isNotNull();
    Map<String, Schema> properties = requestSchema.getProperties();
    assertThat(properties)
        .containsOnlyKeys("title", "name", "priority", "dueDate", "estimatedMinutes", "reminderAt");
    assertThat(properties.get("title").getDescription()).isEqualTo("변경할 제목 (선택, 앞뒤 공백 불가, 1~200자)");
    assertThat(properties.get("name").getDescription()).isEqualTo("카테고리 이름 (선택, 앞뒤 공백 불가, 1~100자)");
    assertThat(properties.get("priority").getDescription())
        .isEqualTo("우선순위 (선택, HIGH, MEDIUM, LOW)");
    assertThat(properties.get("dueDate").getDescription()).isEqualTo("마감일 (선택, ISO 8601 날짜)");
    assertThat(properties.get("estimatedMinutes").getDescription())
        .isEqualTo("예상 학습시간(분, 선택, 1분 이상)");
    assertThat(properties.get("reminderAt").getDescription())
        .isEqualTo("알림 시각 (선택, ISO 8601 date-time, null 명시 시 알림 해제)");
    properties.values().forEach(property -> assertThat(property.getWriteOnly()).isNull());
  }
}
