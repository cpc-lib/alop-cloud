package com.company.alop.agreement.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.application.saga.ReservationCommitPort;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpReservationAssetClientTest {

  private HttpServer server;
  private HttpReservationAssetClient client;
  private final AtomicInteger commitHttpStatus = new AtomicInteger(200);
  private final AtomicInteger releaseHttpStatus = new AtomicInteger(200);
  private final AtomicReference<String> queryStatus = new AtomicReference<>("COMMITTED");
  private final List<String> calls = new CopyOnWriteArrayList<>();
  private final AtomicReference<String> lastBody = new AtomicReference<>();
  private final AtomicReference<String> lastTenantHeader = new AtomicReference<>();

  @BeforeEach
  void setUp() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/internal/v1/reservations/", this::handle);
    server.start();
    client = new HttpReservationAssetClient("http://127.0.0.1:" + server.getAddress().getPort() + "/");
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  private void handle(HttpExchange exchange) throws IOException {
    String path = exchange.getRequestURI().getPath();
    String method = exchange.getRequestMethod();
    calls.add(method + " " + path);
    lastTenantHeader.set(exchange.getRequestHeaders().getFirst("X-Tenant-Id"));
    lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    int status;
    String response;
    if (path.endsWith("/commit")) {
      status = commitHttpStatus.get();
      response = status >= 400 ? "{\"code\":\"ERR\"}" : "{\"code\":\"0\",\"message\":\"ok\"}";
    } else if (path.endsWith("/release")) {
      status = releaseHttpStatus.get();
      response = status >= 400 ? "{\"code\":\"ERR\"}" : "{\"code\":\"0\",\"message\":\"ok\"}";
    } else {
      status = 200;
      response = "{\"code\":\"0\",\"data\":{\"status\":\"" + queryStatus.get() + "\"}}";
    }
    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  @Test
  void commitMapsHttpOutcomesWithoutBlindRetry() {
    assertEquals(ReservationCommitPort.Result.COMMITTED,
        client.commitReservation(100L, 20L, 10L, "req-1"));
    assertTrue(calls.contains("POST /internal/v1/reservations/20/commit"));
    assertEquals("100", lastTenantHeader.get());
    assertTrue(lastBody.get().contains("\"requestId\":\"req-1\""));
    assertTrue(lastBody.get().contains("\"agreementId\":10"));

    commitHttpStatus.set(503);
    assertEquals(ReservationCommitPort.Result.UNKNOWN,
        client.commitReservation(100L, 20L, 10L, "req-2"));
    commitHttpStatus.set(400);
    assertEquals(ReservationCommitPort.Result.FAILED,
        client.commitReservation(100L, 20L, 10L, "req-3"));
  }

  @Test
  void queryMapsReservationStatusAndReleaseFailsOnHttpError() {
    queryStatus.set("COMMITTED");
    assertEquals(ReservationCommitPort.Result.COMMITTED,
        client.queryCommitStatus(100L, 20L, "req-1"));
    assertTrue(calls.contains("GET /internal/v1/reservations/20"));

    queryStatus.set("RELEASED");
    assertEquals(ReservationCommitPort.Result.FAILED,
        client.queryCommitStatus(100L, 20L, "req-1"));
    queryStatus.set("PENDING");
    assertEquals(ReservationCommitPort.Result.UNKNOWN,
        client.queryCommitStatus(100L, 20L, "req-1"));

    client.releaseCommittedReservation(100L, 20L, "req-1");
    assertTrue(calls.contains("POST /internal/v1/reservations/20/release"));
    assertTrue(lastBody.get().contains("AGREEMENT_LOCAL_COMMIT_FAILED"));

    releaseHttpStatus.set(500);
    assertThrows(IllegalStateException.class,
        () -> client.releaseCommittedReservation(100L, 20L, "req-1"));
  }
}
