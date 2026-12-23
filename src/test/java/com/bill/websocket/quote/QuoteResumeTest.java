package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.bill.websocket.TestUser;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuoteResumeTest {

  @LocalServerPort
  private int port;

  @Autowired
  private QuoteBroadcaster broadcaster;

  @Autowired
  private JsonMapper jsonMapper;

  /** 停掉定時的報價和 heartbeat，由測試自己控制。 */
  @MockitoBean
  private QuoteGenerator generator;

  @MockitoBean
  private QuoteHeartbeat heartbeat;

  private final BlockingQueue<JsonNode> received = new LinkedBlockingQueue<>();

  @Test
  void should_replayMissedQuotesBeforeLiveOnes_when_clientReconnects()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    String streamId;
    try (WebSocketSession firstConnection = connect("")) {
      JsonNode welcome = next();
      assertThat(welcome.get("resumed").asBoolean()).isFalse();
      streamId = welcome.get("streamId").asString();
      broadcast(1, 3);
      assertNextSeqs(1, 3);
    }
    await().atMost(5, TimeUnit.SECONDS).until(() -> broadcaster.subscriberCount() == 0);
    broadcast(4, 6);

    try (WebSocketSession secondConnection = connect("?streamId=" + streamId + "&lastSeq=3")) {
      JsonNode welcome = next();
      assertThat(welcome.get("resumed").asBoolean()).isTrue();
      assertThat(welcome.get("replayed").asInt()).isEqualTo(3);
      broadcast(7, 7);
      assertNextSeqs(4, 7);
    }

    try (WebSocketSession afterServerRestart = connect("?streamId=previous-run&lastSeq=3")) {
      assertThat(next().get("resumed").asBoolean()).isFalse();
      broadcast(8, 8);
      assertNextSeqs(8, 8);
    }

    try (WebSocketSession malformed = connect("?streamId=" + streamId + "&lastSeq=abc")) {
      assertThat(next().get("resumed").asBoolean()).isFalse();
    }
  }

  private void broadcast(long first, long last) {
    LongStream.rangeClosed(first, last)
        .forEach(seq -> broadcaster.broadcast(new Quote(seq, "DEMO", BigDecimal.ONE, Instant.EPOCH)));
  }

  private void assertNextSeqs(long first, long last) throws InterruptedException {
    for (long seq = first; seq <= last; seq++) {
      assertThat(next().get("seq").asLong()).isEqualTo(seq);
    }
  }

  private JsonNode next() throws InterruptedException {
    JsonNode message = received.poll(5, TimeUnit.SECONDS);
    assertThat(message).isNotNull();
    return message;
  }

  private WebSocketSession connect(String query) throws InterruptedException, ExecutionException, TimeoutException {
    TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        received.add(jsonMapper.readTree(message.getPayload()));
      }
    };
    return new StandardWebSocketClient().execute(clientHandler, TestUser.headers(),
        URI.create("ws://localhost:" + port + "/ws/quotes" + query)).get(5, TimeUnit.SECONDS);
  }

}
