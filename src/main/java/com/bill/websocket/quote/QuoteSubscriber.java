package com.bill.websocket.quote;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * 一個 client 的送出佇列。只有 writer thread 會呼叫 sendMessage，因此順序固定，也不會同時送出。
 */
@Slf4j
class QuoteSubscriber {

  private static final int QUEUE_CAPACITY = 64;

  private final WebSocketSession session;
  private final BlockingQueue<TextMessage> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
  private final Thread writer;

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
  boolean offer(TextMessage message) {
    return queue.offer(message);
  }

  /**
   * 呼叫端不會被卡住。writer 若正卡在 sendMessage，Tomcat 收到 interrupt 後會放棄送出並關閉連線。
   */
  void stop() {
    writer.interrupt();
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
      session.close(CloseStatus.SESSION_NOT_RELIABLE);
    } catch (IOException e) {
      log.debug("close failed: id: {}, cause: {}", session.getId(), e.toString());
    }
  }

}
