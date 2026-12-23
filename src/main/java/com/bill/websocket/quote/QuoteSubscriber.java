package com.bill.websocket.quote;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * 一個 client 的送出佇列。只有 writer thread 會呼叫 sendMessage，因此順序固定，也不會同時送出。
 */
@Slf4j
class QuoteSubscriber {

  /** 要放得下重連時一次補送的全部報價，另外留 64 則的空間給即時訊息。 */
  private static final int QUEUE_CAPACITY = QuoteHistory.CAPACITY + 64;
  private static final CloseStatus NOT_RESPONDING =
      CloseStatus.SESSION_NOT_RELIABLE.withReason("client not responding");

  private final WebSocketSession session;
  private final BlockingQueue<WebSocketMessage<?>> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
  private final Thread writer;
  private volatile long lastPongNanos = System.nanoTime();
  private volatile CloseStatus closeStatus = NOT_RESPONDING;

  QuoteSubscriber(WebSocketSession session) {
    this.session = session;
    this.writer = Thread.ofVirtual().name("quote-writer-" + session.getId()).unstarted(this::writeLoop);
  }

  void start() {
    writer.start();
  }

  /**
   * 不會等待，佇列已滿時直接回傳 false。
   */
  boolean offer(WebSocketMessage<?> message) {
    return queue.offer(message);
  }

  void pongReceived() {
    lastPongNanos = System.nanoTime();
  }

  /**
   * 用 nanoTime 計算經過的時間，不受系統時間調整影響。
   */
  boolean isPongOverdue(Duration timeout) {
    return System.nanoTime() - lastPongNanos > timeout.toNanos();
  }

  /**
   * 呼叫端不會被卡住。writer 若正卡在 sendMessage，Tomcat 收到 interrupt 後會放棄送出並關閉連線。
   */
  void stop() {
    writer.interrupt();
  }

  /**
   * 關機時使用，告訴 client 這不是故障。只發出通知，用 awaitStopped 等它完成。
   */
  void goAway() {
    closeStatus = CloseStatus.GOING_AWAY;
    stop();
  }

  void awaitStopped(Duration timeout) throws InterruptedException {
    writer.join(timeout);
  }

  private void writeLoop() {
    try {
      while (true) {
        session.sendMessage(queue.take());
      }
    } catch (InterruptedException e) {
      log.debug("writer stopped: id: {}", session.getId());
    } catch (IOException | IllegalStateException e) {
      // 連線已關閉時，Tomcat 丟的是 IllegalStateException
      log.info("send failed: id: {}, cause: {}", session.getId(), e.toString());
    } finally {
      closeSession();
    }
  }

  private void closeSession() {
    try {
      session.close(closeStatus);
    } catch (IOException e) {
      log.debug("close failed: id: {}, cause: {}", session.getId(), e.toString());
    }
  }

}
