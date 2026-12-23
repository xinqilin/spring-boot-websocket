package com.bill.websocket.quote;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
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
  private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

  private final JsonMapper jsonMapper;
  private final Map<String, QuoteSubscriber> subscribers = new ConcurrentHashMap<>();
  private final QuoteHistory history = new QuoteHistory();
  /** gateway 連上 quote-source 後，會換成對方的 streamId。 */
  private String streamId = UUID.randomUUID().toString();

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
   * 呼叫端要依 seq 的順序呼叫。JSON 只轉一次，所有 client 共用。
   */
  synchronized void broadcast(Quote quote) {
    TextMessage message = toMessage(quote);
    history.add(quote.seq(), message);
    subscribers.forEach((sessionId, subscriber) -> sendOrDrop(sessionId, subscriber, message));
  }

  /**
   * 換成另一條 stream，或同一條但中間有補不回來的缺口。舊的歷史已經接不上，所以清空，並通知所有 client 重新開始。
   */
  synchronized void startStream(String newStreamId) {
    streamId = newStreamId;
    history.clear();
    TextMessage message = toMessage(new Welcome(newStreamId, false, 0));
    subscribers.forEach((sessionId, subscriber) -> sendOrDrop(sessionId, subscriber, message));
  }

  /**
   * 目前收到哪裡，還沒有任何報價時是 empty。
   */
  synchronized Optional<ResumePoint> position() {
    return history.lastSeq().map(lastSeq -> new ResumePoint(streamId, lastSeq));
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

  /**
   * Tomcat 關機時會先關掉 socket，client 只會看到 1006。這個事件比 Tomcat 停止更早，才來得及送出 1001。
   */
  @EventListener(ContextClosedEvent.class)
  void closeAll() throws InterruptedException {
    List<QuoteSubscriber> leaving = List.copyOf(subscribers.values());
    leaving.forEach(QuoteSubscriber::goAway);
    long deadline = System.nanoTime() + SHUTDOWN_TIMEOUT.toNanos();
    for (QuoteSubscriber subscriber : leaving) {
      subscriber.awaitStopped(Duration.ofNanos(deadline - System.nanoTime()));
    }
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
