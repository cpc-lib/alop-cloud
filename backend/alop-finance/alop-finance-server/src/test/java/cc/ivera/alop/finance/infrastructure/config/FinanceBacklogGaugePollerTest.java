package cc.ivera.alop.finance.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceBacklogGaugePollerTest {

  @Test
  void refreshesOutboxBacklogGauges() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fingauge_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, status VARCHAR(16) NOT NULL)");
      st.execute("INSERT INTO mq_outbox VALUES (1, 'PENDING'), (2, 'PENDING'), (3, 'PENDING'), (4, 'RETRY'), (5, 'PUBLISHED')");
    }

    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    var poller = new FinanceOutboxRelayConfiguration.FinanceBacklogGaugePoller(ds, registry);
    poller.refresh();

    assertEquals(3.0, registry.get("alop.outbox.backlog").tag("service", "alop-finance").tag("status", "PENDING").gauge().value());
    assertEquals(1.0, registry.get("alop.outbox.backlog").tag("service", "alop-finance").tag("status", "RETRY").gauge().value());
    assertEquals(0.0, registry.get("alop.outbox.backlog").tag("service", "alop-finance").tag("status", "DEAD").gauge().value());
  }

  @Test
  void refreshesSagaDiscrepancyAndBacklogAlertGauges() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finsagagauge_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         InputStream ddlIn = FinanceBacklogGaugePollerTest.class
             .getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql")) {
      for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        String sql = raw.strip();
        if (!sql.isEmpty()) {
          st.execute(sql);
        }
      }
      st.execute("CREATE TABLE refund_amount_reservation ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, reservation_no VARCHAR(64) NOT NULL, "
          + "refund_request_id VARCHAR(128) NOT NULL, payment_order_id BIGINT NOT NULL, "
          + "original_payment_transaction_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, "
          + "currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, "
          + "reserved_amount DECIMAL(18,2) NOT NULL, confirmed_amount DECIMAL(18,2) NOT NULL DEFAULT 0, "
          + "status VARCHAR(32) NOT NULL, expire_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, "
          + "created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      // 1 MANUAL_INTERVENTION with UNKNOWN step, 1 RETRY_WAIT, 1 RUNNING lease-expired
      st.execute("INSERT INTO saga_instance VALUES (1, 100, 'finance.refund.reconcile', 'REF-UNK', 'MANUAL_INTERVENTION', '{}', 1, 'UNKNOWN', NULL, NULL, NULL, 1, '2026-12-28 09:00:00', '2026-12-28 09:00:00')");
      st.execute("INSERT INTO saga_step VALUES (11, 100, 1, 'query_payment_refund', 1, 'UNKNOWN', 1, 'timeout', '2026-12-28 09:00:00')");
      st.execute("INSERT INTO saga_instance VALUES (2, 100, 'finance.refund.reconcile', 'REF-RET', 'RETRY_WAIT', '{}', 2, '503', '2026-12-28 10:05:00', NULL, NULL, 1, '2026-12-28 09:30:00', '2026-12-28 09:30:00')");
      st.execute("INSERT INTO saga_instance VALUES (3, 100, 'finance.refund.reconcile', 'REF-STALE', 'RUNNING', '{}', 0, NULL, NULL, 'worker-dead', '2026-12-28 09:50:00', 1, '2026-12-28 09:40:00', '2026-12-28 09:40:00')");
      // Stale RESERVED refund_amount_reservation (created 10:00 - 30m = 09:30 <= 09:45) with missing saga
      st.execute("INSERT INTO refund_amount_reservation VALUES (101, 100, 'RES-101', 'REF-ORPHAN', 1, 1, 1, 'CNY', 200.00, 200.00, 0.00, 'RESERVED', NULL, 0, '2026-12-28 09:20:00', '2026-12-28 09:20:00')");
      // Stale RESERVED refund_amount_reservation linked to MANUAL_INTERVENTION saga
      st.execute("INSERT INTO refund_amount_reservation VALUES (102, 100, 'RES-102', 'REF-UNK', 2, 2, 1, 'CNY', 300.00, 300.00, 0.00, 'RESERVED', NULL, 0, '2026-12-28 09:10:00', '2026-12-28 09:10:00')");
    }

    Clock clock = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    var poller = new FinanceSagaConfiguration.FinanceSagaMetricsPoller(ds, registry, clock, 15);
    poller.refresh();

    assertEquals(1.0, registry.get("alop.saga.backlog").tag("service", "alop-finance").tag("status", "MANUAL_INTERVENTION").gauge().value());
    assertEquals(1.0, registry.get("alop.saga.backlog").tag("service", "alop-finance").tag("status", "RETRY_WAIT").gauge().value());
    assertEquals(0.0, registry.get("alop.saga.backlog").tag("service", "alop-finance").tag("status", "COMPENSATING").gauge().value());
    assertEquals(1.0, registry.get("alop.saga.lease_expired.backlog").tag("service", "alop-finance").gauge().value());
    assertEquals(1.0, registry.get("alop.saga.step.unknown.backlog").tag("service", "alop-finance").gauge().value());
    assertEquals(2.0, registry.get("alop.saga.discrepancy.refund_reservation_unreconciled").tag("service", "alop-finance").gauge().value());
  }
}
