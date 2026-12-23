package com.bill.websocket.quote;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import org.springframework.web.socket.TextMessage;

/**
 * 最近的報價，重連時用來補送。本身不是 thread-safe，由 QuoteBroadcaster 的 lock 保護。
 */
class QuoteHistory {

  static final int CAPACITY = 100;

  private record Entry(long seq, TextMessage message) {

  }

  private final Deque<Entry> entries = new ArrayDeque<>(CAPACITY);

  void add(long seq, TextMessage message) {
    if (entries.size() == CAPACITY) {
      entries.removeFirst();
    }
    entries.addLast(new Entry(seq, message));
  }

  void clear() {
    entries.clear();
  }

  Optional<Long> lastSeq() {
    return Optional.ofNullable(entries.peekLast()).map(Entry::seq);
  }

  /**
   * lastSeq 之後的所有報價。缺口超出保留範圍、無法完整補上時回傳 empty。
   */
  Optional<List<TextMessage>> after(long lastSeq) {
    if (entries.isEmpty() || lastSeq < entries.getFirst().seq() - 1 || lastSeq > entries.getLast().seq()) {
      return Optional.empty();
    }
    return Optional.of(entries.stream().filter(entry -> entry.seq() > lastSeq).map(Entry::message).toList());
  }

}
