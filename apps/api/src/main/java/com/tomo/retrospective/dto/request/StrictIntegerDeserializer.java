package com.tomo.retrospective.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import java.io.IOException;

/** Jackson 기본 Integer 역직렬화가 소수 절삭이나 문자열·불리언 강제 변환을 허용하는 문제를 막기 위해 정수 계약만 엄격하게 적용한다. */
final class StrictIntegerDeserializer extends StdDeserializer<Integer> {
  private static final long serialVersionUID = 1L;

  /** 집중 회고 점수 정수 전용 역직렬화기를 생성한다. */
  StrictIntegerDeserializer() {
    super(Integer.class);
  }

  /**
   * API 계약에 따라 묵시적 타입 변환 없이 int32 정수 값만 수용한다.
   *
   * @param parser JSON 파서
   * @param context Jackson 역직렬화 컨텍스트
   * @return 검증된 정수 값
   * @throws IOException API 정수 계약을 위반한 토큰인 경우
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
