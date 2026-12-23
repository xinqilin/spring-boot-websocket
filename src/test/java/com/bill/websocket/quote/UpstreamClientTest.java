package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.bill.websocket.TestUser;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring context 扮演 quote-source，gateway 端的物件由測試自己建立，中間是真的 WebSocket 連線。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class UpstreamClientTest {

  private static final Duration NEVER_SILENT = Duration.ofMinutes(1);

  @LocalServerPort
  private int port;

  @Autowired
  private QuoteBroadcaster source;

  @Autowired
  private JsonMapper jsonMapper;

  /** 停掉定時的報價和 heartbeat，由測試自己控制。 */
  @MockitoBean
  private QuoteGenerator generator;

  @MockitoBean
  private QuoteHeartbeat heartbeat;

  /** 連在 gateway 上的瀏覽器收到的訊息。 */
  private final BlockingQueue<StreamMessage> browser = new LinkedBlockingQueue<>();

  private QuoteBroadcaster gateway;
  private UpstreamClient client;

  @BeforeEach
  void setUp() throws IOException, InterruptedException {
    source.startStream(UUID.randomUUID().toString());
    gateway = new QuoteBroadcaster(jsonMapper);
    gateway.add(browserSession());
    assertThat(next()).isInstanceOf(Welcome.class);
  }

  @AfterEach
  void tearDown() {
    client.stop();
    gateway.remove("browser");
    await().atMost(5, TimeUnit.SECONDS).until(() -> source.subscriberCount() == 0);
  }

  @Test
  void should_deliverEveryQuoteOnce_when_connectionKeepsDropping(CapturedOutput output) throws InterruptedException {
    connect(NEVER_SILENT);
    broadcast(1, 3);
    assertNextSeqs(1, 3);

    for (long seq = 4; seq < 13; seq += 3) {
      source.heartbeat(NEVER_SILENT);
      broadcast(seq, seq);
      assertNextSeqs(seq, seq);

      dropGateway();
      broadcast(seq + 1, seq + 2);
      assertNextSeqs(seq + 1, seq + 2);
    }

    assertThat(browser).isEmpty();
    assertThat(output).contains("attempt: 1,").doesNotContain("attempt: 2,");
  }

  @Test
  void should_startNewStream_when_sourceLostItsHistory() throws InterruptedException {
    connect(NEVER_SILENT);
    broadcast(1, 3);
    assertNextSeqs(1, 3);

    dropGateway();
    source.startStream("after-restart");

    assertThat(next()).isEqualTo(new Welcome("after-restart", false, 0));
    broadcast(1, 2);
    assertNextSeqs(1, 2);
  }

  @Test
  void should_reconnectAndResume_when_sourceGoesSilent(CapturedOutput output) throws InterruptedException {
    connect(Duration.ofSeconds(1));
    broadcast(1, 2);
    assertNextSeqs(1, 2);

    await().atMost(5, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(output.getOut()).containsPattern("closed: id: \\S+, code: 4500"));
    broadcast(3, 4);

    assertNextSeqs(3, 4);
    assertThat(output).contains("upstream silent: limit: 1000 ms");
  }

  @Test
  void should_retry_when_handshakeNeverCompletes() throws IOException {
    try (ServerSocket frozenSource = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
      frozenSource.setSoTimeout(10_000);
      client = new UpstreamClient(gateway, jsonMapper, quotesUrl(frozenSource.getLocalPort()), TestUser.headers(),
          NEVER_SILENT);
      client.start();

      try (Socket first = frozenSource.accept(); Socket second = frozenSource.accept()) {
        assertThat(second.getPort()).isNotEqualTo(first.getPort());
      }
    }
  }

  @Test
  void should_sayGoodbyeAndStayDisconnected_when_stopped(CapturedOutput output) throws InterruptedException {
    connect(NEVER_SILENT);

    client.stop();

    assertThat(client.isRunning()).isFalse();
    await().atMost(5, TimeUnit.SECONDS).until(() -> source.subscriberCount() == 0);
    assertThat(output.getOut()).containsPattern("closed: id: \\S+, code: 1001");
  }

  private void connect(Duration silenceLimit) throws InterruptedException {
    client = new UpstreamClient(gateway, jsonMapper, quotesUrl(port), TestUser.headers(), silenceLimit);
    client.start();
    assertThat(next()).isInstanceOfSatisfying(Welcome.class, welcome -> assertThat(welcome.resumed()).isFalse());
  }

  /** 逾時設為 0，所有連線都會被當成沒回 Pong 而踢除。 */
  private void dropGateway() {
    source.heartbeat(Duration.ZERO);
    assertThat(source.subscriberCount()).isZero();
  }

  private void broadcast(long first, long last) {
    LongStream.rangeClosed(first, last).forEach(seq -> source.broadcast(quote(seq)));
  }

  private void assertNextSeqs(long first, long last) throws InterruptedException {
    for (long seq = first; seq <= last; seq++) {
      assertThat(next()).isEqualTo(quote(seq));
    }
  }

  private StreamMessage next() throws InterruptedException {
    StreamMessage message = browser.poll(10, TimeUnit.SECONDS);
    assertThat(message).isNotNull();
    return message;
  }

  private static Quote quote(long seq) {
    return new Quote(seq, "DEMO", new BigDecimal("100.00"), Instant.EPOCH);
  }

  private static URI quotesUrl(int port) {
    return URI.create("ws://localhost:" + port + "/ws/quotes");
  }

  private WebSocketSession browserSession() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class, withSettings().stubOnly());
    when(session.getId()).thenReturn("browser");
    when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/quotes"));
    doAnswer(call -> browser.add(
        jsonMapper.readValue(call.<TextMessage>getArgument(0).getPayload(), StreamMessage.class)))
        .when(session).sendMessage(any());
    return session;
  }

}
