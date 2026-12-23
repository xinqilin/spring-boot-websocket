package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import jakarta.websocket.ContainerProvider;
import jakarta.websocket.WebSocketContainer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SlowClientTest {

  /** 訊息夠大，才能很快塞滿 TCP buffer。 */
  private static final String LARGE_SYMBOL = "X".repeat(256 * 1024);

  @LocalServerPort
  private int port;

  @Autowired
  private QuoteBroadcaster broadcaster;

  /** 停掉每秒的報價，由測試自己控制廣播。 */
  @MockitoBean
  private QuoteGenerator generator;

  @Test
  void should_dropOnlySlowClient_when_itStopsReading()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();

    try (WebSocketSession healthy = connect(received); Socket slow = connectWithoutReading()) {
      await().atMost(5, TimeUnit.SECONDS).until(() -> broadcaster.subscriberCount() == 2);

      long seq = 0;
      while (broadcaster.subscriberCount() == 2) {
        assertThat(++seq).as("slow client should have been dropped").isLessThan(500);
        broadcastAndExpect(seq, received);
      }

      broadcastAndExpect(++seq, received);
      assertThat(broadcaster.subscriberCount()).isEqualTo(1);
      assertClosedByServer(slow);
    }
  }

  private void broadcastAndExpect(long seq, BlockingQueue<String> received) throws InterruptedException {
    broadcaster.broadcast(new Quote(seq, LARGE_SYMBOL, BigDecimal.ONE, Instant.EPOCH));
    assertThat(received.poll(2, TimeUnit.SECONDS)).as("healthy client, seq: %d", seq).contains("\"seq\":" + seq + ",");
  }

  private WebSocketSession connect(BlockingQueue<String> received)
      throws InterruptedException, ExecutionException, TimeoutException {
    WebSocketContainer container = ContainerProvider.getWebSocketContainer();
    container.setDefaultMaxTextMessageBufferSize(2 * LARGE_SYMBOL.length());
    TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        received.add(message.getPayload());
      }
    };
    return new StandardWebSocketClient(container).execute(clientHandler, "ws://localhost:{port}/ws/quotes", port)
        .get(5, TimeUnit.SECONDS);
  }

  /** 完成握手後完全不讀取，模擬卡住的 client。 */
  private Socket connectWithoutReading() throws IOException {
    Socket socket = new Socket();
    socket.setReceiveBufferSize(4 * 1024);
    socket.connect(new InetSocketAddress("localhost", port));
    String handshake = """
        GET /ws/quotes HTTP/1.1\r
        Host: localhost:%d\r
        Connection: Upgrade\r
        Upgrade: websocket\r
        Sec-WebSocket-Version: 13\r
        Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r
        \r
        """.formatted(port);
    socket.getOutputStream().write(handshake.getBytes(StandardCharsets.US_ASCII));
    return socket;
  }

  /** 讀到 EOF（沒有例外）或 connection reset 才算 server 已關閉；讀到逾時代表連線還開著。 */
  private void assertClosedByServer(Socket socket) throws IOException {
    socket.setSoTimeout(5_000);
    Throwable error = catchThrowable(() -> socket.getInputStream().transferTo(OutputStream.nullOutputStream()));
    assertThat(error).satisfiesAnyOf(e -> assertThat(e).isNull(), e -> assertThat(e).isInstanceOf(SocketException.class));
  }

}
