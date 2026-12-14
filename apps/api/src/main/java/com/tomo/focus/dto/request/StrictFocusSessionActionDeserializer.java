package com.tomo.focus.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.tomo.focus.entity.FocusSessionAction;
import java.io.IOException;

/** Jackson 기본 Enum 역직렬화가 숫자나 순서 번호 문자열을 상태 변경 동작으로 묵시 변환하는 문제를 막기 위해 명시된 문자열 동작 이름만 허용한다. */
final class StrictFocusSessionActionDeserializer extends StdDeserializer<FocusSessionAction> {
  private static final long serialVersionUID = 1L;

  /** 집중 세션 상태 변경 동작 전용 역직렬화기를 생성한다. */
  StrictFocusSessionActionDeserializer() {
    super(FocusSessionAction.class);
  }

  /**
   * API 계약에 따라 허용된 문자열 동작 이름만 {@link FocusSessionAction}으로 변환한다.
   *
   * @param parser JSON 파서
   * @param context Jackson 역직렬화 컨텍스트
   * @return 일치하는 상태 변경 동작
   * @throws IOException 문자열 토큰이 아니거나 허용된 동작 이름이 아닌 경우
   */
  @Override
  public FocusSessionAction deserialize(JsonParser parser, DeserializationContext context)
      throws IOException {
    if (parser.currentToken() != JsonToken.VALUE_STRING) {
      return (FocusSessionAction) context.handleUnexpectedToken(FocusSessionAction.class, parser);
    }
    String rawAction = parser.getText();
    try {
      return FocusSessionAction.valueOf(rawAction);
    } catch (IllegalArgumentException exception) {
      return (FocusSessionAction)
          context.handleWeirdStringValue(
              FocusSessionAction.class, rawAction, "허용된 상태 변경 동작 문자열이 아닙니다.");
    }
  }
}
