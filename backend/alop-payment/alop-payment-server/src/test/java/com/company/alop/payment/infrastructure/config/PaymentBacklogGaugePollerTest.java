package com.company.alop.payment.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentBacklogGaugePollerTest {

  @Test
  void refreshesOutboxBacklogAndUnknownGauges() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:paygauge_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, status VARCHAR(16) NOT NULL)");
      st.execute("CREATE TABLE payment_order (id BIGINT PRIMARY KEY, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE refund_order (id BIGINT PRIMARY KEY, status VARCHAR(32) NOT NULL)");
      st.execute("INSERT INTO mq_outbox VALUES (1, 'PENDING'), (2, 'PENDING'), (3, 'RETRY'), (4, 'DEAD'), (5, 'PUBLISHED')");
      st.execute("INSERT INTO payment_order VALUES (1, 'UNKNOWN'), (2, 'UNKNOWN'), (3, 'SUCCEEDED')");
      st.execute("INSERT INTO refund_order VALUES (1, 'UNKNOWN'), (2, 'SUCCESS')");
    }

    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    var poller = new PaymentOutboxRelayConfiguration.PaymentBacklogGaugePoller(ds, registry);
    poller.refresh();

    assertEquals(2.0, registry.get("alop.outbox.backlog").tag("service", "alop-payment").tag("status", "PENDING").gauge().value());
    assertEquals(1.0, registry.get("alop.outbox.backlog").tag("service", "alop-payment").tag("status", "RETRY").gauge().value());
    assertEquals(1.0, registry.get("alop.outbox.backlog").tag("service", "alop-payment").tag("status", "DEAD").gauge().value());
    assertEquals(2.0, registry.get("alop.payment.unknown.count").tag("kind", "payment").gauge().value());
    assertEquals(1.0, registry.get("alop.payment.unknown.count").tag("kind", "refund").gauge().value());
  }
}
