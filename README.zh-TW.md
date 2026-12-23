# spring-boot-websocket

[English](README.md) | 繁體中文

在 Spring Boot 上練習 WebSocket 的專案，分階段涵蓋 client to server、server to server、heartbeat 與重連。

```
瀏覽器 ──ws──> gateway :8080 ──ws──> quote-source :8081
      client to server        server to server
```

階段 1 到 6 和登入驗證已完成。兩個角色都在這個專案裡，用 Spring profile 切換。

## 說明文件

**[閱讀說明文件](https://bill-lin.dev/spring-boot-websocket/?lang=zh)**，用圖解說明協定原理、Spring 實作和各種故障情境。右上角可以切換繁體中文和英文。

原始檔是 [docs/index.html](docs/index.html)，透過 GitHub Pages 發布，也可以直接在本機開啟。

## 環境需求

- JDK 25。專案沒有設定 toolchain resolver，Gradle 不會自動下載。

Spring Boot 4.2.1 和 Gradle 9.9.4 由 build 設定帶入。

## 執行

開兩個 terminal：

```bash
./gradlew bootRun --args='--spring.profiles.active=quote-source'
./gradlew bootRun --args='--spring.profiles.active=gateway'
```

也可以只用一個 process，這時沒有 server to server 連線：

```bash
./gradlew bootRun
```

用 `src/main/resources/application.yaml` 裡的帳號登入，這個帳號只供本機使用。

- <http://localhost:8080>：echo 測試
- <http://localhost:8080/quotes.html>：報價推送，每秒一筆
- <http://localhost:8080/stomp.html>：用 STOMP 做的同樣推送

想看原始的握手，可以執行下面的指令，應該會回 `101`：

```bash
curl -i -N -u demo:local-demo -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==" \
  http://localhost:8080/ws/echo
```

## 測試

```bash
./gradlew test
./gradlew test --tests 'com.bill.websocket.echo.EchoWebSocketTest'
```

## 階段規劃

- [x] 1. 握手與 echo
- [x] 2. Client to server：推送、管理 session、處理慢 client
- [x] 3. Heartbeat：Ping / Pong 逾時與應用層 heartbeat
- [x] 4. 瀏覽器重連：backoff、close code、用 `lastSeq` 補資料
- [x] 5. Server to server：Java client、重連狀態機、正常關機
- [x] 6. 用 STOMP 重做同樣功能，比較差異
- [x] 7. 登入驗證：瀏覽器用 session cookie，gateway 用 Basic
- [ ] 選修：Nginx 後面放兩台 gateway、`wss`

## 專案結構

| 路徑 | 內容 |
|---|---|
| `src/main/java/com/bill/websocket/echo` | 階段 1 的 handler 與設定 |
| `src/main/java/com/bill/websocket/quote` | 階段 2 到 5：報價推送（每個 client 一個 queue 和一條 writer thread）、heartbeat、重連後補送，以及 gateway 對 `quote-source` 的連線 |
| `src/main/java/com/bill/websocket/stomp` | 階段 6：用 STOMP 和 simple broker 重做報價推送 |
| `src/main/java/com/bill/websocket/auth` | 階段 7：誰可以建立連線 |
| `src/main/resources/static` | 測試頁，原生 JavaScript |
| `src/test/java/com/bill/websocket` | 透過真實連線執行的整合測試 |
| `docs` | 說明文件 |
