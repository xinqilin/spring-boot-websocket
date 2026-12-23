package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import com.bill.websocket.TestUser;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.WebSocketContainer;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UnresponsiveClientTest {

  /** 訊息夠大，才能很快塞滿 TCP buffer。 */
  private static final String LARGE_SYMBOL = "X".repeat(256 * 1024);

  /** 測試每 100 毫秒送一次 heartbeat，正常的 client 有約 10 次機會回 Pong。 */
  private static final Duration PONG_TIMEOUT = Duration.ofSeconds(1);

  @LocalServerPort
  private int port;

  @Autowired
  private QuoteBroadcaster broadcaster;

  /** 停掉定時的報價和 heartbeat，由測試自己控制。 */
  @MockitoBean
  private QuoteGenerator generator;

  @MockitoBean
  private QuoteHeartbeat heartbeat;

  @AfterEach
  void waitUntilEveryoneLeft() {
    await().atMost(5, TimeUnit.SECONDS).until(() -> broadcaster.subscriberCount() == 0);
  }

  @Test
  void should_dropOnlySlowClient_when_itStopsReading()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();

    try (WebSocketSession healthy = connect(received); Socket slow = connectWithoutReading()) {
      await().atMost(5, TimeUnit.SECONDS).until(() -> broadcaster.subscriberCount() == 2);
      assertThat(received.poll(5, TimeUnit.SECONDS)).contains("\"type\":\"welcome\"");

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

  @Test
  void should_dropOnlySilentClient_when_pongIsOverdue()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();

    try (WebSocketSession healthy = connect(received); Socket silent = connectWithoutReading()) {
      await().atMost(5, TimeUnit.SECONDS).until(() -> broadcaster.subscriberCount() == 2);
      assertThat(received.poll(5, TimeUnit.SECONDS)).contains("\"type\":\"welcome\"");

      beatUntil(() -> broadcaster.subscriberCount() == 1);
      assertThat(readCloseCode(silent)).isEqualTo(CloseStatus.SESSION_NOT_RELIABLE.getCode());

      long keepBeatingUntil = System.nanoTime() + 2 * PONG_TIMEOUT.toNanos();
      beatUntil(() -> System.nanoTime() > keepBeatingUntil);
      assertThat(broadcaster.subscriberCount()).isEqualTo(1);
      assertThat(healthy.isOpen()).isTrue();
      assertThat(received).isNotEmpty().containsOnly("{\"type\":\"heartbeat\"}");
    }
  }

  private void beatUntil(Callable<Boolean> condition) {
    await().atMost(5, TimeUnit.SECONDS).pollInterval(100, TimeUnit.MILLISECONDS).until(() -> {
      broadcaster.heartbeat(PONG_TIMEOUT);
      return condition.call();
    });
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
    return new StandardWebSocketClient(container).execute(clientHandler, TestUser.headers(),
        URI.create("ws://localhost:" + port + "/ws/quotes")).get(5, TimeUnit.SECONDS);
  }

  /** 完成握手後不讀取，也不回 Pong，模擬卡住的 client。 */
  private Socket connectWithoutReading() throws IOException {
    Socket socket = new Socket();
    socket.setReceiveBufferSize(4 * 1024);
    socket.connect(new InetSocketAddress("localhost", port));
    String handshake = """
        GET /ws/quotes HTTP/1.1\r
        Host: localhost:%d\r
        Authorization: %s\r
        Connection: Upgrade\r
        Upgrade: websocket\r
        Sec-WebSocket-Version: 13\r
        Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r
        \r
        """.formatted(port, TestUser.headers().getFirst(HttpHeaders.AUTHORIZATION));
    socket.getOutputStream().write(handshake.getBytes(StandardCharsets.US_ASCII));
    return socket;
  }

  /** 讀到 EOF（沒有例外）或 connection reset 才算 server 已關閉；讀到逾時代表連線還開著。 */
  private void assertClosedByServer(Socket socket) throws IOException {
    socket.setSoTimeout(5_000);
    Throwable error = catchThrowable(() -> socket.getInputStream().transferTo(OutputStream.nullOutputStream()));
    assertThat(error).satisfiesAnyOf(e -> assertThat(e).isNull(),
        e -> assertThat(e).isInstanceOf(SocketException.class));
  }

  /** 略過握手回應和其他 frame，回傳 close frame 的代碼。只處理小於 126 bytes 的 frame，這個測試用不到更大的。 */
  private int readCloseCode(Socket socket) throws IOException {
    socket.setSoTimeout(5_000);
    DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
    StringBuilder handshake = new StringBuilder();
    while (!handshake.toString().endsWith("\r\n\r\n")) {
      handshake.append((char) in.readUnsignedByte());
    }
    while (true) {
      int opcode = in.readUnsignedByte() & 0x0F;
      byte[] payload = in.readNBytes(in.readUnsignedByte());
      if (opcode == 0x8) {
        return ByteBuffer.wrap(payload).getShort();
      }
    }
  }

}
