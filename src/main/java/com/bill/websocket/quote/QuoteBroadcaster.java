package com.bill.websocket.quote;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
@RequiredArgsConstructor
class QuoteBroadcaster {

  private final JsonMapper jsonMapper;
  private final Map<String, QuoteSubscriber> subscribers = new ConcurrentHashMap<>();

  void add(WebSocketSession session) {
    QuoteSubscriber subscriber = new QuoteSubscriber(session);
    subscriber.start();
    subscribers.put(session.getId(), subscriber);
    log.info("subscribed: id: {}, total: {}", session.getId(), subscriberCount());
  }

  void remove(String sessionId) {
    QuoteSubscriber subscriber = subscribers.remove(sessionId);
    if (subscriber != null) {
      subscriber.stop();
      log.info("unsubscribed: id: {}, total: {}", sessionId, subscriberCount());
    }
  }

  /**
   * 只能由同一條 thread 呼叫，每個 client 收到的順序才會一致。JSON 只轉一次，所有 client 共用。
   */
  void broadcast(Quote quote) {
    TextMessage message = new TextMessage(jsonMapper.writeValueAsString(quote));
    subscribers.forEach((sessionId, subscriber) -> {
      if (!subscriber.offer(message)) {
        log.warn("slow client dropped: id: {}, seq: {}", sessionId, quote.seq());
        remove(sessionId);
      }
    });
  }

  int subscriberCount() {
    return subscribers.size();
  }

}
