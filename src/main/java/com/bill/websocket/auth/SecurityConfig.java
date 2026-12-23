package com.bill.websocket.auth;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

/**
 * WebSocket 的握手是一般的 HTTP GET，所以和其他網址用同一套檢查。
 */
@Configuration
class SecurityConfig {

  /**
   * 瀏覽器用表單登入，之後握手會自動帶上 session cookie。gateway 這類程式用 Basic header，不會建立 session。
   * 預設的 401 會附上 WWW-Authenticate，頁面檢查登入狀態時，瀏覽器會跳出內建的帳密視窗，所以 /ws 改用單純的 401。
   */
  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http) {
    return http.authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
        .formLogin(Customizer.withDefaults())
        .httpBasic(Customizer.withDefaults())
        .exceptionHandling(errors -> errors.defaultAuthenticationEntryPointFor(
            new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), pathPattern("/ws/**")))
        .build();
  }

}
