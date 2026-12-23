package com.bill.websocket.quote;

import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * seq 每筆加 1，client 靠它判斷中間有沒有漏收。
 */
@JsonTypeName("quote")
record Quote(long seq, String symbol, BigDecimal price, Instant time) implements StreamMessage {

}
