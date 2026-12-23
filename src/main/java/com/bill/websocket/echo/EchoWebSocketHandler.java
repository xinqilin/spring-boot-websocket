package com.bill.websocket.echo;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * 所有連線共用同一個 handler instance，每條連線的狀態只能放在 {@link WebSocketSession}。
 */
@Slf4j
public class EchoWebSocketHandler extends TextWebSocketHandler {

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    log.info("connected: id: {}, remote: {}", session.getId(), session.getRemoteAddress());
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
    log.info("received: id: {}, payload: {}", session.getId(), message.getPayload());
    session.sendMessage(new TextMessage("echo: " + message.getPayload()));
  }

  @Override
  public void handleTransportError(WebSocketSession session, Throwable exception) {
    log.warn("transport error: id: {}", session.getId(), exception);
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    log.info("closed: id: {}, code: {}, reason: {}", session.getId(), status.getCode(), status.getReason());
  }

}
