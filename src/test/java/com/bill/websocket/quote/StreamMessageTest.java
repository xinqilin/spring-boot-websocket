package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

class StreamMessageTest {

  private final JsonMapper jsonMapper = JsonMapper.builder().build();

  static Stream<StreamMessage> messages() {
    return Stream.of(new Welcome("stream-1", true, 3), new Heartbeat(),
        new Quote(7, "DEMO", new BigDecimal("100.00"), Instant.parse("2026-01-02T03:04:05.678Z")));
  }

  /** gateway 會先解析再轉送，任何欄位都不能變，包括價格的小數位數。 */
  @ParameterizedTest
  @MethodSource("messages")
  void should_keepEveryField_when_messageIsRelayed(StreamMessage message) {
    String json = jsonMapper.writeValueAsString(message);

    StreamMessage parsed = jsonMapper.readValue(json, StreamMessage.class);

    assertThat(parsed).isEqualTo(message);
    assertThat(jsonMapper.writeValueAsString(parsed)).isEqualTo(json);
  }

}
