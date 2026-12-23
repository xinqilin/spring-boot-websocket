package com.bill.websocket.quote;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.WebSocketClient;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * gateway 對 quote-source 的連線。整個週期（連線、等到斷線、等待、再連）只由一條 thread 負責，所以不會同時有兩條連線。
 */
@Slf4j
@RequiredArgsConstructor
class UpstreamClient implements SmartLifecycle {

  private static final CloseStatus NOT_RESPONDING =
      CloseStatus.SESSION_NOT_RELIABLE.withReason("server not responding");
  private static final Duration STOP_TIMEOUT = Duration.ofSeconds(5);

  private final QuoteBroadcaster broadcaster;
  private final JsonMapper jsonMapper;
  private final URI sourceUrl;
  private final WebSocketHttpHeaders headers;
  private final Duration silenceLimit;
  private final WebSocketClient client = new StandardWebSocketClient();
  private volatile Thread worker;

  @Override
  public void start() {
    worker = Thread.ofVirtual().name("upstream-client").start(this::keepConnected);
  }

  /**
   * 等 worker 送出 close frame 再返回，quote-source 才會看到 1001，而不是 1006。
   */
  @Override
  public void stop() {
    worker.interrupt();
    try {
      worker.join(STOP_TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Override
  public boolean isRunning() {
    return worker != null && worker.isAlive();
  }

  private void keepConnected() {
    int attempt = 0;
    try {
      while (true) {
        if (connectUntilLost()) {
          attempt = 0;
        }
        Duration delay = backoff(attempt++);
        log.info("upstream reconnecting: attempt: {}, delay: {} ms", attempt, delay.toMillis());
        Thread.sleep(delay);
      }
    } catch (InterruptedException e) {
      log.info("upstream client stopped");
    }
  }

  /**
   * 回傳這條連線是否曾經穩定，是的話重連次數從頭算。
   */
  private boolean connectUntilLost() throws InterruptedException {
    UpstreamConnection connection = new UpstreamConnection(broadcaster, jsonMapper);
    CompletableFuture<WebSocketSession> connecting = client.execute(connection, headers, resumeUrl());
    try {
      WebSocketSession session = connecting.get();
      if (!connection.awaitClosed(silenceLimit)) {
        log.warn("upstream silent: limit: {} ms", silenceLimit.toMillis());
        close(session, NOT_RESPONDING);
      }
    } catch (ExecutionException e) {
      log.warn("upstream connect failed: cause: {}", e.getCause().toString());
    } finally {
      connection.abandon();
      // 關機時若還在握手，等握手完成後再關閉。已經關閉的連線不受影響
      connecting.thenAccept(session -> close(session, CloseStatus.GOING_AWAY));
    }
    return connection.isStable();
  }

  private URI resumeUrl() {
    return broadcaster.position().map(position -> position.addTo(sourceUrl)).orElse(sourceUrl);
  }

  private void close(WebSocketSession session, CloseStatus status) {
    try {
      session.close(status);
    } catch (IOException e) {
      log.debug("upstream close failed: cause: {}", e.toString());
    }
  }

  /**
   * 上限依序是 1、2、4、8、16、30 秒，實際等待是 0 到上限之間的隨機值。
   */
  private static Duration backoff(int attempt) {
    long ceilingMillis = Math.min(30_000, 1_000L << Math.min(attempt, 5));
    return Duration.ofMillis(ThreadLocalRandom.current().nextLong(ceilingMillis + 1));
  }

}
