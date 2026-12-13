package com.tomo.retrospective.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.tomo.retrospective.entity.FocusDistractionCode;
import java.io.IOException;

/** Jackson 기본 Enum 역직렬화가 숫자·순서 번호 문자열을 방해요소 코드로 묵시 변환하는 문제를 막기 위해 명시된 문자열 코드 이름만 허용한다. */
final class StrictFocusDistractionCodeDeserializer extends StdDeserializer<FocusDistractionCode> {
  private static final long serialVersionUID = 1L;

  /** 집중 회고 방해요소 코드 전용 역직렬화기를 생성한다. */
  StrictFocusDistractionCodeDeserializer() {
    super(FocusDistractionCode.class);
  }

  /**
   * API 계약에 따라 허용된 문자열 코드 이름만 {@link FocusDistractionCode}로 변환한다.
   *
   * @param parser JSON 파서
   * @param context Jackson 역직렬화 컨텍스트
   * @return 일치하는 방해요소 코드
   * @throws IOException 문자열 토큰이 아니거나 허용된 방해요소 코드 이름이 아닌 경우
   */
  @Override
  public FocusDistractionCode deserialize(JsonParser parser, DeserializationContext context)
      throws IOException {
    if (parser.currentToken() != JsonToken.VALUE_STRING) {
      return (FocusDistractionCode)
          context.handleUnexpectedToken(FocusDistractionCode.class, parser);
    }
    String rawCode = parser.getText();
    try {
      return FocusDistractionCode.valueOf(rawCode);
    } catch (IllegalArgumentException exception) {
      return (FocusDistractionCode)
          context.handleWeirdStringValue(
              FocusDistractionCode.class, rawCode, "허용된 방해요소 코드 문자열이 아닙니다.");
    }
  }
}
