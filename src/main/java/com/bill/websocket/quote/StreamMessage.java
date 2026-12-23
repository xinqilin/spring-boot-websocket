package com.bill.websocket.quote;

import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * server 送出的訊息，JSON 以 type 欄位區分。sealed 讓 Jackson 找得到所有類型，switch 也不會漏掉任何一種。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed interface StreamMessage permits Welcome, Quote, Heartbeat {

}
