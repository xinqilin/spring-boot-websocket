package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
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
    BlockingQueue<Quote> first = new LinkedBlockingQueue<>();
    BlockingQueue<Quote> second = new LinkedBlockingQueue<>();

    try (WebSocketSession a = connect(first); WebSocketSession b = connect(second)) {
      for (BlockingQueue<Quote> received : List.of(first, second)) {
        Quote quote = received.poll(5, TimeUnit.SECONDS);
        assertThat(quote).isNotNull();
        assertThat(received.poll(5, TimeUnit.SECONDS)).extracting(Quote::seq).isEqualTo(quote.seq() + 1);
      }
    }
  }

  private WebSocketSession connect(BlockingQueue<Quote> received)
      throws InterruptedException, ExecutionException, TimeoutException {
    TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        received.add(jsonMapper.readValue(message.getPayload(), Quote.class));
      }
    };
    return new StandardWebSocketClient().execute(clientHandler, "ws://localhost:{port}/ws/quotes", port)
        .get(5, TimeUnit.SECONDS);
  }

}
