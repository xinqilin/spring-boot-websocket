package com.bill.websocket.echo;

import static org.assertj.core.api.Assertions.assertThat;

import com.bill.websocket.TestUser;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EchoWebSocketTest {

  @LocalServerPort
  private int port;

  @Test
  void should_receiveEcho_when_clientSendsText()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        received.add(message.getPayload());
      }
    };

    try (WebSocketSession session = new StandardWebSocketClient().execute(clientHandler, TestUser.headers(),
        URI.create("ws://localhost:" + port + "/ws/echo")).get(5, TimeUnit.SECONDS)) {
      session.sendMessage(new TextMessage("hello"));

      assertThat(received.poll(5, TimeUnit.SECONDS)).isEqualTo("echo: hello");
    }
  }

}
