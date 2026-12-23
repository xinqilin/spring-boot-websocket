package com.bill.websocket.quote;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;

/**
 * 連線後的第一則訊息。resumed 為 false 代表無法接續，client 要從下一筆報價重新開始。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonTypeName("welcome")
record Welcome(String streamId, boolean resumed, int replayed) {

}
