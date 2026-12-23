# spring-boot-websocket

English | [繁體中文](README.zh-TW.md)

A learning project for WebSocket in Spring Boot. It covers client-to-server and server-to-server connections, heartbeat, and reconnect, one stage at a time.

```
browser ──ws──> gateway :8080 ──ws──> quote-source :8081
     client to server        server to server
```

The echo endpoint and the quote push exist so far, both in one process. The two roles above are the target for stage 5.

## Guide

**[Read the guide](https://bill-lin.dev/spring-boot-websocket/?lang=en)**. It explains the protocol, the Spring implementation, and the failure cases, with diagrams. Switch between English and Traditional Chinese at the top right.

The source is [docs/index.html](docs/index.html), published with GitHub Pages. It also opens as a local file.

## Requirements

- JDK 25. No toolchain resolver is configured, so Gradle will not download it.

Spring Boot 4.2.1 and Gradle 9.9.4 come with the build.

## Run

```bash
./gradlew bootRun
```

- <http://localhost:8080>: echo test
- <http://localhost:8080/quotes.html>: quote push, one per second

To see the raw handshake, which should answer `101`:

```bash
curl -i -N -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==" \
  http://localhost:8080/ws/echo
```

## Test

```bash
./gradlew test
./gradlew test --tests 'com.bill.websocket.echo.EchoWebSocketTest'
```

## Roadmap

- [x] 1. Handshake and echo
- [x] 2. Client to server: push, session registry, slow clients
- [x] 3. Heartbeat: ping/pong timeout and an application-level heartbeat
- [x] 4. Browser reconnect: backoff, close codes, filling gaps with `lastSeq`
- [ ] 5. Server to server: Java client, reconnect state machine, clean shutdown
- [ ] 6. The same features with STOMP, for comparison
- [ ] 7. Optional: authentication, several gateways, Nginx with `wss`

## Layout

| Path | Content |
|---|---|
| `src/main/java/com/bill/websocket/echo` | Stage 1 handler and its configuration |
| `src/main/java/com/bill/websocket/quote` | Stages 2 to 4: quote push with one queue and one writer thread per client, heartbeat, and replay after a reconnect |
| `src/main/resources/static` | Test pages, plain JavaScript |
| `src/test/java/com/bill/websocket` | Integration tests over real connections |
| `docs` | The guide |
