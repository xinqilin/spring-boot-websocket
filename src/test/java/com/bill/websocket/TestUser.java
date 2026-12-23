package com.bill.websocket;

import org.springframework.web.socket.WebSocketHttpHeaders;

/** application.yaml 裡的本機帳號。 */
public final class TestUser {

  public static final String NAME = "demo";
  public static final String PASSWORD = "local-demo";

  private TestUser() {
  }

  public static WebSocketHttpHeaders headers() {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    headers.setBasicAuth(NAME, PASSWORD);
    return headers;
  }

}
