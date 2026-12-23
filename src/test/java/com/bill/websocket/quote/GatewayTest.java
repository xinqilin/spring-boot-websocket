package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.bill.websocket.SpringBootWebsocketApplication;
import com.bill.websocket.TestUser;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * 用兩個 profile 各啟動一個完整的應用程式，設定和 bean 的組合都和實際執行時相同。
 */
@ExtendWith(OutputCaptureExtension.class)
class GatewayTest {

  private final JsonMapper jsonMapper = JsonMapper.builder().build();
  private final BlockingQueue<StreamMessage> browser = new LinkedBlockingQueue<>();
  private final CompletableFuture<CloseStatus> browserClosed = new CompletableFuture<>();

  @Test
  void should_keepBrowserConnected_when_quoteSourceRestarts(CapturedOutput output)
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    ConfigurableApplicationContext source = run("quote-source", "--server.port=0");
    int sourcePort = portOf(source);

    try (ConfigurableApplicationContext gateway = run("gateway", "--server.port=0",
        "--quote-source.url=ws://localhost:" + sourcePort + "/ws/quotes");
        WebSocketSession session = connectBrowser(portOf(gateway))) {
      long seq = next(Quote.class).seq();
      assertThat(next(Quote.class).seq()).isEqualTo(seq + 1);

      source.close();
      assertThat(output).contains("upstream closed: code: 1001");
      browser.clear();
      source = run("quote-source", "--server.port=" + sourcePort);

      assertThat(next(Welcome.class).resumed()).isFalse();
      long seqAfterRestart = next(Quote.class).seq();
      assertThat(next(Quote.class).seq()).isEqualTo(seqAfterRestart + 1);
      assertThat(session.isOpen()).isTrue();

      gateway.close();
      assertThat(browserClosed.get(5, TimeUnit.SECONDS)).isEqualTo(CloseStatus.GOING_AWAY);
    } finally {
      source.close();
    }
  }

  private static ConfigurableApplicationContext run(String profile, String... args) {
    return new SpringApplicationBuilder(SpringBootWebsocketApplication.class).profiles(profile).run(args);
  }

  private static int portOf(ConfigurableApplicationContext context) {
    return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
  }

  /** 略過其他類型，heartbeat 可能出現在任何位置。15 秒是總時限，否則不斷進來的 heartbeat 會讓它永遠等下去。 */
  private <M extends StreamMessage> M next(Class<M> type) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    StreamMessage message;
    do {
      message = browser.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
      assertThat(message).as("waiting for: %s", type.getSimpleName()).isNotNull();
    } while (!type.isInstance(message));
    return type.cast(message);
  }

  private WebSocketSession connectBrowser(int port) throws InterruptedException, ExecutionException, TimeoutException {
    TextWebSocketHandler clientHandler = new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        browser.add(jsonMapper.readValue(message.getPayload(), StreamMessage.class));
      }

      @Override
      public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        browserClosed.complete(status);
      }
    };
    return new StandardWebSocketClient().execute(clientHandler, TestUser.headers(),
        URI.create("ws://localhost:" + port + "/ws/quotes")).get(5, TimeUnit.SECONDS);
  }

}
