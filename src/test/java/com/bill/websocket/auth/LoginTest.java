package com.bill.websocket.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.bill.websocket.TestUser;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * 用 JDK 的 HttpClient 扮演瀏覽器：登入後保留 cookie，握手時自動帶上。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoginTest {

  @LocalServerPort
  private int port;

  private final HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
  private final CompletableFuture<Integer> closeCode = new CompletableFuture<>();

  @AfterEach
  void closeBrowser() {
    browser.shutdownNow();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/ws/echo", "/ws/quotes", "/ws/stomp"})
  void should_reject401WithoutBrowserDialog_when_handshakeHasNoLogin(String path) {
    HttpResponse<?> response = handshakeFailure(path, origin());

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate")).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/ws/echo", "/ws/quotes", "/ws/stomp"})
  void should_reject403_when_otherSiteUsesTheLoginCookie(String path) throws IOException, InterruptedException {
    logIn();

    assertThat(handshakeFailure(path, "http://localhost:1").statusCode()).isEqualTo(403);
  }

  /** server 端沒有為此寫程式，是 Tomcat 依照 Jakarta WebSocket 規範做的。 */
  @ParameterizedTest
  @ValueSource(strings = {"/ws/echo", "/ws/quotes", "/ws/stomp"})
  void should_closeWith1008_when_userLogsOut(String path)
      throws IOException, InterruptedException, ExecutionException, TimeoutException {
    logIn();
    connect(path, origin()).join();
    assertThat(statusOf(path)).as("logged in").isNotEqualTo(401);

    submit("/logout", "");

    assertThat(closeCode.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
    assertThat(statusOf(path)).as("logged out").isEqualTo(401);
  }

  private void logIn() throws IOException, InterruptedException {
    HttpResponse<String> response =
        submit("/login", "username=" + TestUser.NAME + "&password=" + TestUser.PASSWORD + "&");
    assertThat(response.headers().firstValue("Location")).hasValueSatisfying(
        location -> assertThat(location).doesNotContain("error"));
  }

  /** 和瀏覽器一樣，先打開頁面取得 CSRF token，再送出表單。 */
  private HttpResponse<String> submit(String path, String fields) throws IOException, InterruptedException {
    String form = browser.send(HttpRequest.newBuilder(uri("http", path)).build(),
        HttpResponse.BodyHandlers.ofString()).body();
    Matcher token = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(form);
    assertThat(token.find()).isTrue();
    return browser.send(HttpRequest.newBuilder(uri("http", path))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(fields + "_csrf=" + token.group(1))).build(),
        HttpResponse.BodyHandlers.ofString());
  }

  /** 頁面在握手失敗後，用這個請求判斷是不是沒有登入。 */
  private int statusOf(String path) throws IOException, InterruptedException {
    return browser.send(HttpRequest.newBuilder(uri("http", path)).HEAD().build(),
        HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  private HttpResponse<?> handshakeFailure(String path, String origin) {
    Throwable error = catchThrowable(() -> connect(path, origin).join());
    assertThat(error).isInstanceOf(CompletionException.class).hasCauseInstanceOf(WebSocketHandshakeException.class);
    return ((WebSocketHandshakeException) error.getCause()).getResponse();
  }

  private CompletableFuture<WebSocket> connect(String path, String origin) {
    return browser.newWebSocketBuilder().header("Origin", origin).buildAsync(uri("ws", path), new WebSocket.Listener() {
      @Override
      public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        closeCode.complete(statusCode);
        return null;
      }
    });
  }

  private String origin() {
    return uri("http", "").toString();
  }

  private URI uri(String scheme, String path) {
    return URI.create(scheme + "://localhost:" + port + path);
  }

}
