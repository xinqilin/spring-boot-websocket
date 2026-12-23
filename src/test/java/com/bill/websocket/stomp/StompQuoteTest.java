package com.bill.websocket.stomp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.bill.websocket.SpringBootWebsocketApplication;
import com.bill.websocket.TestUser;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StompQuoteTest {

  private static final String NO_HEARTBEAT = "0,0";

  @LocalServerPort
  private int port;

  @Autowired
  private SimpMessagingTemplate template;

  @Autowired
  private SimpleBrokerMessageHandler broker;

  @Autowired
  private JsonMapper jsonMapper;

  /** 停掉定時的報價，由測試自己控制。 */
  @MockitoBean
  private StompQuotePublisher publisher;

  @AfterEach
  void waitUntilEveryoneLeft() {
    awaitSubscribers(0);
  }

  @Test
  void should_deliverInOrder_when_quotesArePublishedQuickly()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    int quotes = 2_000;
    try (StompProbe first = StompProbe.subscribe(port, NO_HEARTBEAT);
        StompProbe second = StompProbe.subscribe(port, NO_HEARTBEAT)) {
      awaitSubscribers(2);
      for (long seq = 1; seq <= quotes; seq++) {
        publish(seq, "DEMO");
      }

      for (long seq = 1; seq <= quotes; seq++) {
        assertThat(seqOf(first.nextBody())).isEqualTo(seq);
        assertThat(seqOf(second.nextBody())).isEqualTo(seq);
      }
    }
  }

  @Test
  void should_ignoreQuotesFromClients_when_theySendToTheTopic()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    try (StompProbe victim = StompProbe.subscribe(port, NO_HEARTBEAT);
        StompProbe attacker = StompProbe.subscribe(port, NO_HEARTBEAT)) {
      awaitSubscribers(2);

      attacker.send("SEND\ndestination:" + StompQuotePublisher.DESTINATION + "\n\n{\"fake\":true}\0");

      await().during(Duration.ofMillis(500)).atMost(5, TimeUnit.SECONDS).until(victim.frames::isEmpty);
      publish(1, "DEMO");
      assertThat(seqOf(victim.nextBody())).isEqualTo(1);
    }
  }

  @Test
  void should_dropOnlySilentClient_when_heartbeatIsOverdue()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    try (StompProbe healthy = StompProbe.subscribe(port, "200,200");
        StompProbe silent = StompProbe.subscribe(port, "200,200")) {
      awaitSubscribers(2);

      await().atMost(5, TimeUnit.SECONDS).pollInterval(100, TimeUnit.MILLISECONDS).until(() -> {
        healthy.send(StompProbe.HEARTBEAT);
        return silent.closed.isDone();
      });

      assertThat(silent.closed.get()).isEqualTo(CloseStatus.PROTOCOL_ERROR);
      assertThat(silent.frames).contains(StompProbe.HEARTBEAT).anyMatch(frame -> frame.startsWith("ERROR\n"));
      assertThat(healthy.closed).isNotDone();
      awaitSubscribers(1);
    }
  }

  @Test
  void should_dropOnlySlowClient_when_itStopsReading()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    CountDownLatch testFinished = new CountDownLatch(1);
    StompProbe slow = new StompProbe() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        super.handleTextMessage(session, message);
        if (message.getPayload().startsWith("MESSAGE")) {
          awaitUninterruptibly(testFinished);
        }
      }
    };
    String largeSymbol = "X".repeat(256 * 1024);

    try (StompProbe healthy = StompProbe.subscribe(port, NO_HEARTBEAT); slow) {
      slow.connect(port, NO_HEARTBEAT);
      awaitSubscribers(2);

      long seq = 0;
      while (subscribers() == 2) {
        assertThat(++seq).as("slow client should have been dropped").isLessThan(500);
        publish(seq, largeSymbol);
        assertThat(seqOf(healthy.nextBody())).isEqualTo(seq);
      }

      publish(++seq, largeSymbol);
      assertThat(seqOf(healthy.nextBody())).isEqualTo(seq);
      testFinished.countDown();
    }
  }

  @Test
  void should_sayGoodbye_when_serverStops()
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    try (ConfigurableApplicationContext server = new SpringApplicationBuilder(SpringBootWebsocketApplication.class)
        .run("--server.port=0");
        StompProbe client = StompProbe.subscribe(
            server.getEnvironment().getRequiredProperty("local.server.port", Integer.class), NO_HEARTBEAT)) {
      server.close();

      assertThat(client.closed.get(5, TimeUnit.SECONDS)).isEqualTo(CloseStatus.GOING_AWAY);
    }
  }

  /** 頁面寫死了 webjar 的版本，升級時漏改會在這裡失敗。 */
  @Test
  void should_serveStompLibrary_when_pageAsksForIt() throws IOException, InterruptedException {
    Matcher script = Pattern.compile("src=\"(/webjars/[^\"]+)\"").matcher(get("/stomp.html").body());

    assertThat(script.find()).isTrue();
    assertThat(get(script.group(1)).statusCode()).isEqualTo(200);
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
          .header(HttpHeaders.AUTHORIZATION, TestUser.headers().getFirst(HttpHeaders.AUTHORIZATION)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }

  private void publish(long seq, String symbol) {
    template.convertAndSend(StompQuotePublisher.DESTINATION,
        new StompQuote(seq, symbol, BigDecimal.ONE, Instant.EPOCH));
  }

  private long seqOf(String body) {
    return jsonMapper.readValue(body, StompQuote.class).seq();
  }

  private void awaitSubscribers(int expected) {
    await().atMost(5, TimeUnit.SECONDS).until(() -> subscribers() == expected);
  }

  private int subscribers() {
    SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
    headers.setDestination(StompQuotePublisher.DESTINATION);
    Message<byte[]> message = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    return broker.getSubscriptionRegistry().findSubscriptions(message).size();
  }

  private static void awaitUninterruptibly(CountDownLatch latch) {
    try {
      latch.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** 把 server 的 heartbeat 從 10 秒縮短為 200 毫秒，逾時就是 600 毫秒。 */
  @TestConfiguration
  static class ShortHeartbeat {

    @Bean
    static BeanPostProcessor shortHeartbeat() {
      return new BeanPostProcessor() {
        @Override
        public Object postProcessBeforeInitialization(Object bean, String beanName) {
          if (bean instanceof SimpleBrokerMessageHandler broker) {
            broker.setHeartbeatValue(new long[] {200, 200});
          }
          return bean;
        }
      };
    }

  }

}
