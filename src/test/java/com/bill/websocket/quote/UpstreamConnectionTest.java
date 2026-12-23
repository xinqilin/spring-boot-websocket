package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

class UpstreamConnectionTest {

  private final JsonMapper jsonMapper = JsonMapper.builder().build();
  private final QuoteBroadcaster gateway = new QuoteBroadcaster(jsonMapper);
  private final UpstreamConnection connection = new UpstreamConnection(gateway, jsonMapper);
  private final WebSocketSession session = mock(WebSocketSession.class);

  @Test
  void should_ignoreLateQuotes_when_connectionWasAbandoned() {
    connection.handleTextMessage(session, quote(1));
    connection.abandon();
    connection.handleTextMessage(session, quote(2));

    assertThat(gateway.position()).hasValueSatisfying(position -> assertThat(position.lastSeq()).isEqualTo(1));
  }

  private TextMessage quote(long seq) {
    return new TextMessage(jsonMapper.writeValueAsString(new Quote(seq, "DEMO", BigDecimal.ONE, Instant.EPOCH)));
  }

}
