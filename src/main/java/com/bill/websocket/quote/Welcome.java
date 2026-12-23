package com.bill.websocket.quote;

import com.fasterxml.jackson.annotation.JsonTypeName;

/**
 * 連線後的第一則訊息，途中換成另一條 stream 時也會再送一次。resumed 為 false 代表無法接續，client 要從下一筆報價重新開始。
 */
@JsonTypeName("welcome")
record Welcome(String streamId, boolean resumed, int replayed) implements StreamMessage {

}
