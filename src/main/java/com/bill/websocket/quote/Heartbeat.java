package com.bill.websocket.quote;

import com.fasterxml.jackson.annotation.JsonTypeName;

@JsonTypeName("heartbeat")
record Heartbeat() implements StreamMessage {

}
