package com.bill.websocket.quote;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * 對 quote-source 的一次連線，斷線後就丟掉，重連時另建一個。
 */
@Slf4j
@RequiredArgsConstructor
class UpstreamConnection extends TextWebSocketHandler {

  private final QuoteBroadcaster broadcaster;
  private final JsonMapper jsonMapper;
  private final CountDownLatch closed = new CountDownLatch(1);
  private volatile long lastMessageNanos = System.nanoTime();
  private volatile boolean stable;
  private boolean abandoned;

  @Override
  protected synchronized void handleTextMessage(WebSocketSession session, TextMessage message) {
    if (abandoned) {
      return;
    }
    lastMessageNanos = System.nanoTime();
    switch (jsonMapper.readValue(message.getPayload(), StreamMessage.class)) {
      case Welcome welcome -> onWelcome(welcome);
      case Quote quote -> broadcaster.broadcast(quote);
      case Heartbeat _ -> stable = true;
    }
  }

  private void onWelcome(Welcome welcome) {
    log.info("upstream connected: resumed: {}, replayed: {}", welcome.resumed(), welcome.replayed());
    if (!welcome.resumed()) {
      broadcaster.startStream(welcome.streamId());
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    log.info("upstream closed: code: {}", status.getCode());
    closed.countDown();
  }

  /**
   * 等到連線結束。回傳 true 代表連線已關閉，false 代表超過 silenceLimit 沒有任何訊息。
   */
  boolean awaitClosed(Duration silenceLimit) throws InterruptedException {
    while (true) {
      long remaining = silenceLimit.toNanos() - (System.nanoTime() - lastMessageNanos);
      if (remaining <= 0) {
        return false;
      }
      if (closed.await(remaining, TimeUnit.NANOSECONDS)) {
        return true;
      }
    }
  }

  /**
   * 之後收到的訊息一律忽略。和 handleTextMessage 共用 lock，返回時已沒有處理到一半的報價，續傳位置才會準確。
   */
  synchronized void abandon() {
    abandoned = true;
  }

  /**
   * 撐到 heartbeat 才算穩定，避免遇到「接受後馬上斷線」的 server 時不停快速重試。
   */
  boolean isStable() {
    return stable;
  }

}
