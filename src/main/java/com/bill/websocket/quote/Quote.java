package com.bill.websocket.quote;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * seq 每筆加 1，client 靠它判斷中間有沒有漏收。JSON 會多一個 "type":"quote"，用來和 heartbeat 區分。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonTypeName("quote")
record Quote(long seq, String symbol, BigDecimal price, Instant time) {

}
