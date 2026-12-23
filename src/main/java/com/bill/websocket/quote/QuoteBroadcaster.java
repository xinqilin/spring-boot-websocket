package com.bill.websocket.quote;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
@RequiredArgsConstructor
class QuoteBroadcaster {

  private static final TextMessage HEARTBEAT = new TextMessage("{\"type\":\"heartbeat\"}");

  private final JsonMapper jsonMapper;
  private final Map<String, QuoteSubscriber> subscribers = new ConcurrentHashMap<>();
  private final QuoteHistory history = new QuoteHistory();
  private final String streamId = UUID.randomUUID().toString();

  /**
   * 和 broadcast 共用同一個 lock：補送完成並加入名單之前，不會有新報價插進來，所以不會漏收，也不會亂序。
   */
  synchronized void add(WebSocketSession session) {
    Optional<List<TextMessage>> missed = ResumePoint.from(session.getUri())
        .filter(resumePoint -> resumePoint.streamId().equals(streamId))
        .flatMap(resumePoint -> history.after(resumePoint.lastSeq()));
    List<TextMessage> replay = missed.orElse(List.of());

    QuoteSubscriber subscriber = new QuoteSubscriber(session);
    subscriber.offer(toMessage(new Welcome(streamId, missed.isPresent(), replay.size())));
    replay.forEach(subscriber::offer);
    subscribers.put(session.getId(), subscriber);
    subscriber.start();
    log.info("subscribed: id: {}, resumed: {}, replayed: {}, total: {}", session.getId(), missed.isPresent(),
        replay.size(), subscriberCount());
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
  synchronized void broadcast(Quote quote) {
    TextMessage message = toMessage(quote);
    history.add(quote.seq(), message);
    subscribers.forEach((sessionId, subscriber) -> sendOrDrop(sessionId, subscriber, message));
  }

  void pongReceived(String sessionId) {
    QuoteSubscriber subscriber = subscribers.get(sessionId);
    if (subscriber != null) {
      subscriber.pongReceived();
    }
  }

  /**
   * 踢除太久沒回 Pong 的 client，其餘送出 Ping 給瀏覽器核心、heartbeat 給頁面上的 JavaScript。
   */
  void heartbeat(Duration pongTimeout) {
    subscribers.forEach((sessionId, subscriber) -> {
      if (subscriber.isPongOverdue(pongTimeout)) {
        log.warn("pong timeout: id: {}", sessionId);
        remove(sessionId);
      } else {
        sendOrDrop(sessionId, subscriber, new PingMessage(), HEARTBEAT);
      }
    });
  }

  private void sendOrDrop(String sessionId, QuoteSubscriber subscriber, WebSocketMessage<?>... messages) {
    for (WebSocketMessage<?> message : messages) {
      if (!subscriber.offer(message)) {
        log.warn("slow client dropped: id: {}", sessionId);
        remove(sessionId);
        return;
      }
    }
  }

  private TextMessage toMessage(Object payload) {
    return new TextMessage(jsonMapper.writeValueAsString(payload));
  }

  int subscriberCount() {
    return subscribers.size();
  }

}
