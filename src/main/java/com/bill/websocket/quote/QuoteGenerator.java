package com.bill.websocket.quote;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 假的報價來源，階段 5 會移到獨立的 quote-source process。
 */
@Component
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
