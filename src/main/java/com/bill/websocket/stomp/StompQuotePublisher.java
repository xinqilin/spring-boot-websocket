package com.bill.websocket.stomp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 自己產生報價，和 quote package 互不相關，兩種做法才能分開比較。
 */
@Component
@RequiredArgsConstructor
class StompQuotePublisher {

  static final String DESTINATION = "/topic/quotes";

  private final SimpMessagingTemplate template;
  private long seq;
  private BigDecimal price = new BigDecimal("100.00");

  @Scheduled(fixedRate = 1000)
  void publish() {
    price = price.add(BigDecimal.valueOf(ThreadLocalRandom.current().nextInt(-50, 51), 2));
    template.convertAndSend(DESTINATION, new StompQuote(++seq, "DEMO", price, Instant.now()));
  }

}
