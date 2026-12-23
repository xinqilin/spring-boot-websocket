package com.bill.websocket.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;

class QuoteHistoryTest {

  private final QuoteHistory history = new QuoteHistory();

  @Test
  void should_returnEverythingAfterLastSeq_when_gapIsCovered() {
    addQuotes(1, 5);

    assertThat(history.after(3)).hasValueSatisfying(messages ->
        assertThat(messages).extracting(TextMessage::getPayload).containsExactly("4", "5"));
  }

  @Test
  void should_returnNothingToReplay_when_clientIsUpToDate() {
    addQuotes(1, 5);

    assertThat(history.after(5)).hasValueSatisfying(messages -> assertThat(messages).isEmpty());
  }

  @Test
  void should_coverExactlyCapacity_when_oldQuotesAreEvicted() {
    addQuotes(1, QuoteHistory.CAPACITY + 10);

    assertThat(history.after(10)).hasValueSatisfying(messages -> assertThat(messages).hasSize(QuoteHistory.CAPACITY));
    assertThat(history.after(9)).isEmpty();
  }

  @Test
  void should_refuse_when_lastSeqIsAheadOfServer() {
    addQuotes(1, 5);

    assertThat(history.after(6)).isEmpty();
  }

  @Test
  void should_refuse_when_nothingWasBroadcastYet() {
    assertThat(history.after(0)).isEmpty();
  }

  private void addQuotes(long first, long last) {
    LongStream.rangeClosed(first, last).forEach(seq -> history.add(seq, new TextMessage(Long.toString(seq))));
  }

}
