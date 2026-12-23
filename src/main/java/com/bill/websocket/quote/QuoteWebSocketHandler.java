package com.bill.websocket.quote;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Slf4j
@Component
@RequiredArgsConstructor
class QuoteWebSocketHandler extends TextWebSocketHandler {

  private final QuoteBroadcaster broadcaster;

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    broadcaster.add(session);
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    log.info("closed: id: {}, code: {}", session.getId(), status.getCode());
    broadcaster.remove(session.getId());
  }

}
