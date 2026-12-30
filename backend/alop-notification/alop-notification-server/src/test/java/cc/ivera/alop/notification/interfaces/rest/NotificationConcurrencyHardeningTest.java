package cc.ivera.alop.notification.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.security.CallbackSecretResolver;
import cc.ivera.alop.framework.security.InMemoryCallbackReplayGuard;
import cc.ivera.alop.notification.application.service.NotificationManagementService;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Concurrency hardening unit tests for P0-14 (atomic retryDelivery + idempotent replay)
 * and P1-23 (callback replay nonce released on retryable 503 failure).
 */
class NotificationConcurrencyHardeningTest {

  private static JdbcDataSource setupDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:noti_conc_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE notification_message ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, message_no VARCHAR(64) NOT NULL, "
          + "category VARCHAR(32) NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, "
          + "rule_code VARCHAR(64) NOT NULL, trigger_key VARCHAR(128) NOT NULL, "
          + "recipient_ref_type VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, "
          + "priority INT NOT NULL DEFAULT 100, dedup_key VARCHAR(256) NOT NULL, "
          + "created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_delivery ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, notification_message_id BIGINT NOT NULL, "
          + "channel VARCHAR(32) NOT NULL, template_code VARCHAR(64) NOT NULL, template_version INT NOT NULL, "
          + "provider_code VARCHAR(64) NULL, provider_message_id VARCHAR(256) NULL, "
          + "provider_request_no VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, "
          + "retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, delivered_at TIMESTAMP NULL, "
          + "version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE notification_delivery_attempt ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, delivery_id BIGINT NOT NULL, "
          + "attempt_no INT NOT NULL, provider_request_no VARCHAR(128) NOT NULL, "
          + "result_type VARCHAR(32) NOT NULL, attempted_at TIMESTAMP NOT NULL, "
          + "UNIQUE (tenant_id, provider_request_no))");
      st.execute("INSERT INTO notification_message VALUES ("
          + "1, 100, 'NM-10', 'TRANSACTIONAL', 'BILL', 500, 'BILL_DUE', 'DUE_3D', 'CUSTOMER', 'PENDING', 100, 'k10', "
          + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO notification_delivery VALUES ("
          + "10, 100, 1, 'SMS', 'T1', 1, 'ALI_SMS', 'pm-10', 'req-10', 'FAILED', 0, NULL, NULL, 0, "
          + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    return ds;
  }

  @Test
  void concurrentRetryWithSameIdempotencyKeyIncrementsOnceAndReplaysCleanly() throws Exception {
    JdbcDataSource ds = setupDb();
    Clock fixed = Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneOffset.UTC);
    NotificationManagementService svc = new NotificationManagementService(
        ds, new AtomicLong(1000L)::incrementAndGet, fixed);

    int threads = 8;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger okOrReplay = new AtomicInteger();
    AtomicInteger unexpectedErrors = new AtomicInteger();
    List<Future<?>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        ready.countDown();
        try {
          go.await();
          var view = svc.retryDelivery(100L, 10L, "idem-retry-race-1");
          if ("RETRY_QUEUED".equals(view.status()) && view.retryCount() == 1) {
            okOrReplay.incrementAndGet();
          }
        } catch (Exception ex) {
          if (!(ex instanceof BusinessException be
              && "OPTIMISTIC_LOCK_CONFLICT".equals(be.error().code()))) {
            unexpectedErrors.incrementAndGet();
          }
        }
      }));
    }
    ready.await();
    go.countDown();
    for (Future<?> f : futures) {
      f.get();
    }
    pool.shutdown();

    assertEquals(0, unexpectedErrors.get());
    assertEquals(true, okOrReplay.get() >= 1);

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      try (ResultSet rs = st.executeQuery("SELECT retry_count, version FROM notification_delivery WHERE id = 10")) {
        rs.next();
        assertEquals(1, rs.getInt(1), "retry_count must increment strictly once");
        assertEquals(1, rs.getInt(2), "version must increment strictly once");
      }
      try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM notification_delivery_attempt WHERE delivery_id = 10")) {
        rs.next();
        assertEquals(1, rs.getInt(1), "Strictly 1 delivery attempt row must be recorded");
      }
    }
  }

  @Test
  void callbackReleasesReplayNonceOnRetryable503SoProviderRetrySucceeds() throws Exception {
    JdbcDataSource ds = setupDb();
    Instant fixedNow = Instant.parse("2026-12-30T01:00:00Z");
    Clock fixed = Clock.fixed(fixedNow, ZoneOffset.UTC);
    AtomicBoolean failOnce = new AtomicBoolean(true);
    NotificationManagementService flakySvc = new NotificationManagementService(
        ds, new AtomicLong(2000L)::incrementAndGet, fixed) {
      @Override
      public Map<String, Object> processProviderCallback(
          String channel, String providerCode, String providerMessageId, String eventStatus)
          throws SQLException {
        if (failOnce.compareAndSet(true, false)) {
          throw new SQLException("Transient DB connection blip");
        }
        return Map.of("updated", true, "status", "DELIVERED", "channel", channel, "providerCode", providerCode);
      }
    };

    String secret = "noti-cb-secret";
    InMemoryCallbackReplayGuard guard = new InMemoryCallbackReplayGuard(100, fixed);
    NotificationCallbackController controller = new NotificationCallbackController(
        flakySvc,
        new CallbackSecretResolver(secret),
        true, 300L, fixed, guard);

    String ts = Long.toString(fixedNow.getEpochSecond());
    String nonce = "nonce-transient-503";
    String body = "{\"providerMessageId\":\"pm-10\",\"status\":\"DELIVERED\"}";
    String sig = NotificationCallbackController.hmacSha256Hex(secret, ts + "." + nonce + "." + body);

    // First attempt hits transient DB error -> 503 and releases nonce
    var first = controller.smsCallback("ALI_SMS", sig, ts, nonce, null, body);
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, first.getStatusCode());

    // Immediate provider retry with exact same nonce MUST succeed (not falsely REPLAY_DETECTED)
    var retry = controller.smsCallback("ALI_SMS", sig, ts, nonce, null, body);
    assertEquals(HttpStatus.OK, retry.getStatusCode());
    assertEquals(true, retry.getBody().updated());

    // Third call after 200 OK IS rejected as REPLAY_DETECTED
    var dup = controller.smsCallback("ALI_SMS", sig, ts, nonce, null, body);
    assertEquals(HttpStatus.FORBIDDEN, dup.getStatusCode());
    assertEquals("REPLAY_DETECTED", dup.getBody().code());
  }
}
