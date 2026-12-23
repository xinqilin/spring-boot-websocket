package com.bill.websocket.quote;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 10 秒一次，容許漏掉一次 Pong。client 失聯後 20 到 30 秒會被發現。
 */
@Component
@RequiredArgsConstructor
class QuoteHeartbeat {

  private static final Duration PONG_TIMEOUT = Duration.ofSeconds(25);

  private final QuoteBroadcaster broadcaster;

  @Scheduled(fixedRate = 10, timeUnit = TimeUnit.SECONDS)
  void beat() {
    broadcaster.heartbeat(PONG_TIMEOUT);
  }

}
