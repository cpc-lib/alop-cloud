package cc.ivera.alop.agreement.infrastructure.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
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

  private static final String INTERNAL_TOKEN = "0123456789abcdef0123456789abcdef";

  private HttpServer server;
  private HttpReservationAssetClient client;
  private final AtomicInteger commitHttpStatus = new AtomicInteger(200);
  private final AtomicInteger releaseHttpStatus = new AtomicInteger(200);
  private final AtomicInteger queryHttpStatus = new AtomicInteger(200);
  private final AtomicReference<String> queryStatus = new AtomicReference<>("COMMITTED");
  private final List<String> calls = new CopyOnWriteArrayList<>();
  private final AtomicReference<String> lastBody = new AtomicReference<>();
  private final AtomicReference<String> lastTenantHeader = new AtomicReference<>();
  private final AtomicReference<String> lastInternalToken = new AtomicReference<>();

  @BeforeEach
  void setUp() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/internal/v1/reservations/", this::handle);
    server.start();
    client = new HttpReservationAssetClient(
        "http://127.0.0.1:" + server.getAddress().getPort() + "/", INTERNAL_TOKEN);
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
    lastInternalToken.set(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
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
      status = queryHttpStatus.get();
      response = status >= 400 ? "{\"code\":\"ERR\"}"
          : "{\"code\":\"0\",\"data\":{\"status\":\"" + queryStatus.get() + "\"}}";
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
    assertEquals(INTERNAL_TOKEN, lastInternalToken.get());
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

  @Test
  void rejectedInternalCredentialsRaiseInternalAuthFailedInsteadOfBusinessOutcome() {
    commitHttpStatus.set(403);
    BusinessException commitError = assertThrows(BusinessException.class,
        () -> client.commitReservation(100L, 20L, 10L, "req-403"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), commitError.error().code());

    queryHttpStatus.set(401);
    BusinessException queryError = assertThrows(BusinessException.class,
        () -> client.queryCommitStatus(100L, 20L, "req-401"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), queryError.error().code());

    releaseHttpStatus.set(403);
    BusinessException releaseError = assertThrows(BusinessException.class,
        () -> client.releaseCommittedReservation(100L, 20L, "req-403"));
    assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), releaseError.error().code());
  }
}
