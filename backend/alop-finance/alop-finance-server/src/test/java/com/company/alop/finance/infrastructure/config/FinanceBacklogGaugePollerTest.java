package com.company.alop.finance.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.Statement;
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
}
