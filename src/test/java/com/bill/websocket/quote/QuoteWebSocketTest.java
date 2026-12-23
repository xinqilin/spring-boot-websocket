package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.bill.websocket.TestUser;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuoteWebSocketTest {

  @LocalServerPort
  private int port;

  @Autowired
  private JsonMapper jsonMapper;

  @Test
  void should_pushConsecutiveQuotesToEveryClient_when_connected()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    BlockingQueue<JsonNode> first = new LinkedBlockingQueue<>();
    BlockingQueue<JsonNode> second = new LinkedBlockingQueue<>();

    try (WebSocketSession a = connect(first); WebSocketSession b = connect(second)) {
      for (BlockingQueue<JsonNode> received : List.of(first, second)) {
        assertThat(next(received, "welcome").get("resumed").asBoolean()).isFalse();
        long seq = next(received, "quote").get("seq").asLong();
        assertThat(next(received, "quote").get("seq").asLong()).isEqualTo(seq + 1);
      }
    }
  }

  /** 略過其他類型，heartbeat 可能出現在任何位置。 */
  private JsonNode next(BlockingQueue<JsonNode> received, String type) throws InterruptedException {
    JsonNode message;
    do {
      message = received.poll(5, TimeUnit.SECONDS);
      assertThat(message).as("waiting for: %s", type).isNotNull();
    } while (!message.get("type").asString().equals(type));
    return message;
  }

  private WebSocketSession connect(BlockingQueue<JsonNode> received)
      throws InterruptedException, ExecutionException, TimeoutException {
    TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        received.add(jsonMapper.readTree(message.getPayload()));
      }
    };
    return new StandardWebSocketClient().execute(clientHandler, TestUser.headers(),
        URI.create("ws://localhost:" + port + "/ws/quotes")).get(5, TimeUnit.SECONDS);
  }

}
