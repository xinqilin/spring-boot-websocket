package com.bill.websocket.quote;

import java.net.URI;
import java.util.Optional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * client 斷線前收到哪裡。server 重啟後 seq 會從頭開始，所以要連同 streamId 一起比對。
 */
record ResumePoint(String streamId, long lastSeq) {

  /**
   * 沒有參數或格式不對時，都當作第一次連線。
   */
  static Optional<ResumePoint> from(URI uri) {
    MultiValueMap<String, String> params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
    String streamId = params.getFirst("streamId");
    String lastSeq = params.getFirst("lastSeq");
    if (streamId == null || lastSeq == null || !lastSeq.matches("\\d{1,18}")) {
      return Optional.empty();
    }
    return Optional.of(new ResumePoint(streamId, Long.parseLong(lastSeq)));
  }

  /**
   * from 的反向操作，gateway 重連 quote-source 時使用。
   */
  URI addTo(URI uri) {
    return UriComponentsBuilder.fromUri(uri).queryParam("streamId", streamId).queryParam("lastSeq", lastSeq).build()
        .toUri();
  }

}
