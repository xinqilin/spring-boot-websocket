package com.bill.websocket.stomp;

import static org.assertj.core.api.Assertions.assertThat;

import com.bill.websocket.TestUser;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.WebSocketContainer;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * 直接收發 STOMP 文字 frame 的 client。不會自動送 heartbeat，測試才能扮演沒有回應的 client。
 */
class StompProbe extends TextWebSocketHandler implements AutoCloseable {

  static final String HEARTBEAT = "\n";

  final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
  final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
  private WebSocketSession session;

  /** heartbeat 是 CONNECT 的 heart-beat header，「0,0」代表雙方都不送。 */
  static StompProbe subscribe(int port, String heartbeat)
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    return new StompProbe().connect(port, heartbeat);
  }

  StompProbe connect(int port, String heartbeat)
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    WebSocketContainer container = ContainerProvider.getWebSocketContainer();
    container.setDefaultMaxTextMessageBufferSize(1024 * 1024);
    session = new StandardWebSocketClient(container).execute(this, TestUser.headers(),
        URI.create("ws://localhost:" + port + "/ws/stomp")).get(5, TimeUnit.SECONDS);
    send("CONNECT\naccept-version:1.2\nhost:localhost\nheart-beat:" + heartbeat + "\n\n\0");
    assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("CONNECTED\n");
    send("SUBSCRIBE\nid:0\ndestination:" + StompQuotePublisher.DESTINATION + "\n\n\0");
    return this;
  }

  void send(String frame) throws IOException {
    session.sendMessage(new TextMessage(frame));
  }

  /** 略過 heartbeat，回傳下一則報價的 JSON。 */
  String nextBody() throws InterruptedException {
    String frame;
    do {
      frame = frames.poll(5, TimeUnit.SECONDS);
      assertThat(frame).isNotNull();
    } while (frame.equals(HEARTBEAT));
    assertThat(frame).startsWith("MESSAGE\n");
    return frame.substring(frame.indexOf("\n\n") + 2, frame.length() - 1);
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    frames.add(message.getPayload());
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    closed.complete(status);
  }

  @Override
  public void close() throws IOException {
    session.close();
  }

}
