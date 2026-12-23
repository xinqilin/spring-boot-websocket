package com.bill.websocket.stomp;

import java.math.BigDecimal;
import java.time.Instant;

record StompQuote(long seq, String symbol, BigDecimal price, Instant time) {

}
