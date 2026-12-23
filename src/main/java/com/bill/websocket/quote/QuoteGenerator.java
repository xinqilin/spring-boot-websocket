package com.bill.websocket.quote;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 假的報價來源。gateway 的報價來自 quote-source，所以不啟用。沒有指定 profile 時也會啟用，單一 process 就能跑。
 */
@Component
@Profile("!gateway")
@RequiredArgsConstructor
class QuoteGenerator {

  private final QuoteBroadcaster broadcaster;
  private long seq;
  private BigDecimal price = new BigDecimal("100.00");

  @Scheduled(fixedRate = 1000)
  void generate() {
    price = price.add(BigDecimal.valueOf(ThreadLocalRandom.current().nextInt(-50, 51), 2));
    broadcaster.broadcast(new Quote(++seq, "DEMO", price, Instant.now()));
  }

}
