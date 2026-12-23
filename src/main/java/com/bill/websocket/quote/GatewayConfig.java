package com.bill.websocket.quote;

import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@Profile("gateway")
class GatewayConfig {

  /** quote-source 每 10 秒送一次 heartbeat，上限和頁面相同。 */
  private static final Duration SILENCE_LIMIT = Duration.ofSeconds(25);

  @Bean
  UpstreamClient upstreamClient(QuoteBroadcaster broadcaster, JsonMapper jsonMapper,
      @Value("${quote-source.url}") URI sourceUrl) {
    return new UpstreamClient(broadcaster, jsonMapper, sourceUrl, SILENCE_LIMIT);
  }

}
