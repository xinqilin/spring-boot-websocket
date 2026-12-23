package com.bill.websocket.stomp;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.messaging.SubProtocolWebSocketHandler;

@Configuration
@EnableWebSocketMessageBroker
class StompConfig implements WebSocketMessageBrokerConfigurer {

  private final TaskScheduler scheduler;

  /** scheduler 由 STOMP 自己的設定建立，而那份設定又需要這個 class，所以用 @Lazy 避免循環依賴。 */
  StompConfig(@Lazy TaskScheduler scheduler) {
    this.scheduler = scheduler;
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/ws/stomp");
  }

  /**
   * 沒有設定 scheduler 就沒有 heartbeat，設定後預設是雙向各 10 秒。預設也不保證順序，因為訊息由多條 thread 送出。
   */
  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.setPreservePublishOrder(true);
    registry.enableSimpleBroker("/topic").setTaskScheduler(scheduler);
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(new SubscribeOnlyInterceptor());
  }

  /**
   * STOMP 預設比 Tomcat 晚停止，那時 socket 已經關閉，client 只會看到 1006。所以提早送出 1001。
   */
  @EventListener
  void closeAll(ContextClosedEvent event) {
    event.getApplicationContext().getBean(SubProtocolWebSocketHandler.class).stop();
  }

  /**
   * client 送往 /topic 的訊息，simple broker 會直接廣播給所有人。這裡只有 server 能發布報價，所以一律丟棄。
   */
  private static class SubscribeOnlyInterceptor implements ChannelInterceptor {

    @Override
    public @Nullable Message<?> preSend(Message<?> message, MessageChannel channel) {
      return SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) == SimpMessageType.MESSAGE ? null : message;
    }

  }

}
