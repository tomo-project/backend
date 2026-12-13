package com.tomo.retrospective.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import java.io.IOException;

/** 소수·문자열·불리언·int32 범위 초과 값의 묵시적 변환을 거부하고 순수 int32 정수 토큰만 역직렬화한다. */
final class StrictIntegerDeserializer extends StdDeserializer<Integer> {
  private static final long serialVersionUID = 1L;

  /** {@link Integer} 전용 엄격 역직렬화기를 생성한다. */
  StrictIntegerDeserializer() {
    super(Integer.class);
  }

  /**
   * JSON 정수 토큰이 int32 범위인 경우에만 {@link Integer}로 변환한다.
   *
   * @param parser JSON 파서
   * @param context Jackson 역직렬화 컨텍스트
   * @return int32 정수 값
   * @throws IOException 정수 토큰이 아니거나 int32 범위를 벗어난 경우
   */
  @Override
  public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException {
    if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT
        || parser.getNumberType() != JsonParser.NumberType.INT) {
      return (Integer) context.handleUnexpectedToken(Integer.class, parser);
    }
    return parser.getIntValue();
  }
}
