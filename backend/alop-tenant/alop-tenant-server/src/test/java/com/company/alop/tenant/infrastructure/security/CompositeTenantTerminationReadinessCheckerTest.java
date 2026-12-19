package com.company.alop.tenant.infrastructure.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CompositeTenantTerminationReadinessCheckerTest {

  @Test
  void aggregatesDownstreamReadinessStrictlyAndFailsClosed() throws Exception {
    // Empty URLs or missing token -> blocked
    assertFalse(new CompositeTenantTerminationReadinessChecker(
        List.of(), "tok", Duration.ofSeconds(1), Duration.ofSeconds(1)).check(10L).isReady());
    assertFalse(new CompositeTenantTerminationReadinessChecker(
        List.of("http://127.0.0.1:1/check"), "", Duration.ofSeconds(1), Duration.ofSeconds(1)).check(10L).isReady());

    AtomicInteger secondStatus = new AtomicInteger(200);
    String[] secondBody = {"{\"data\":{\"ready\":true}}"};
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();
    server.createContext("/svc1", ex -> {
      String tok = ex.getRequestHeaders().getFirst("X-Internal-Token");
      byte[] body = ("secret-tok".equals(tok) ? "{\"ready\":true}" : "{\"ready\":false}").getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders("secret-tok".equals(tok) ? 200 : 403, body.length);
      try (OutputStream os = ex.getResponseBody()) { os.write(body); }
    });
    server.createContext("/svc2", ex -> {
      byte[] body = secondBody[0].getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(secondStatus.get(), body.length);
      try (OutputStream os = ex.getResponseBody()) { os.write(body); }
    });
    server.start();
    try {
      String u1 = "http://127.0.0.1:" + port + "/svc1";
      String u2 = "http://127.0.0.1:" + port + "/svc2";
      CompositeTenantTerminationReadinessChecker checker = new CompositeTenantTerminationReadinessChecker(
          List.of(u1, u2), "secret-tok", Duration.ofSeconds(1), Duration.ofSeconds(2));

      assertTrue(checker.check(10L).isReady());

      secondBody[0] = "{\"data\":{\"ready\":false}}";
      assertFalse(checker.check(10L).isReady());

      secondBody[0] = "{\"data\":{\"ready\":true}}";
      secondStatus.set(500);
      assertFalse(checker.check(10L).isReady());

      CompositeTenantTerminationReadinessChecker badToken = new CompositeTenantTerminationReadinessChecker(
          List.of(u1), "wrong-tok", Duration.ofSeconds(1), Duration.ofSeconds(2));
      assertEquals(false, badToken.check(10L).isReady());
    } finally {
      server.stop(0);
    }
  }
}
