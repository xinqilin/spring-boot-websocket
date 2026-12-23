package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

class QuoteBroadcasterTest {

  private static final int CONNECTIONS = 500;

  private final JsonMapper jsonMapper = JsonMapper.builder().build();
  private final QuoteBroadcaster broadcaster = new QuoteBroadcaster(jsonMapper);
  private final AtomicLong latestSeq = new AtomicLong();
  private volatile boolean finished;

  @Test
  void should_notLoseOrReorderQuotes_when_clientsResumeDuringBroadcast() throws IOException, InterruptedException {
    broadcastNext();
    List<String> firstMessage = new CopyOnWriteArrayList<>();
    broadcaster.add(session("probe", () -> "", firstMessage));
    await().until(() -> !firstMessage.isEmpty());
    String streamId = jsonMapper.readTree(firstMessage.getFirst()).get("streamId").asString();
    broadcaster.remove("probe");

    Thread publisher = Thread.ofPlatform().start(() -> {
      while (!finished) {
        broadcastNext();
        LockSupport.parkNanos(100_000);
      }
    });
    try {
      for (int i = 0; i < CONNECTIONS; i++) {
        AtomicLong resumedFrom = new AtomicLong();
        List<String> messages = new CopyOnWriteArrayList<>();
        broadcaster.add(session("client-" + i, () -> {
          resumedFrom.set(latestSeq.get());
          return "?streamId=" + streamId + "&lastSeq=" + resumedFrom;
        }, messages));
        await().pollInterval(1, TimeUnit.MILLISECONDS).until(() -> messages.size() >= 4);
        broadcaster.remove("client-" + i);

        long lastSeq = resumedFrom.get();
        // writer 可能還在加入訊息，先複製一份再檢查
        List<String> firstFour = List.copyOf(messages).subList(0, 4);
        assertThat(jsonMapper.readTree(firstFour.getFirst()).get("resumed").asBoolean()).isTrue();
        assertThat(firstFour.subList(1, 4)).extracting(json -> jsonMapper.readTree(json).get("seq").asLong())
            .containsExactly(lastSeq + 1, lastSeq + 2, lastSeq + 3);
      }
    } finally {
      finished = true;
      publisher.join();
    }
  }

  private void broadcastNext() {
    broadcaster.broadcast(new Quote(latestSeq.get() + 1, "DEMO", BigDecimal.ONE, Instant.EPOCH));
    latestSeq.incrementAndGet();
  }

  /** query 在 broadcaster 讀取網址時才計算，續傳的位置才會緊貼正在廣播的報價。 */
  private WebSocketSession session(String id, Supplier<String> query, List<String> messages) throws IOException {
    WebSocketSession session = mock(WebSocketSession.class, withSettings().stubOnly());
    when(session.getId()).thenReturn(id);
    when(session.getUri()).thenAnswer(call -> URI.create("ws://localhost/ws/quotes" + query.get()));
    doAnswer(call -> messages.add(call.<TextMessage>getArgument(0).getPayload())).when(session).sendMessage(any());
    return session;
  }

}
