package com.company.alop.agreement.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementBacklogGaugePollerTest {

  @Test
  void refreshesOutboxAndSalesUnknownGauges() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:aggauge_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, status VARCHAR(16) NOT NULL)");
      st.execute("CREATE TABLE sale_online_filing (id BIGINT PRIMARY KEY, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE sale_mortgage_application (id BIGINT PRIMARY KEY, status VARCHAR(32) NOT NULL)");
      st.execute("INSERT INTO mq_outbox VALUES (1, 'PENDING'), (2, 'DEAD')");
      st.execute("INSERT INTO sale_online_filing VALUES (1, 'UNKNOWN'), (2, 'FILED')");
      st.execute("INSERT INTO sale_mortgage_application VALUES (1, 'UNKNOWN'), (2, 'UNKNOWN')");
    }

    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    var poller = new AgreementOutboxRelayConfiguration.AgreementBacklogGaugePoller(ds, registry);
    poller.refresh();

    assertEquals(1.0, registry.get("alop.outbox.backlog").tag("service", "alop-agreement").tag("status", "PENDING").gauge().value());
    assertEquals(0.0, registry.get("alop.outbox.backlog").tag("service", "alop-agreement").tag("status", "RETRY").gauge().value());
    assertEquals(1.0, registry.get("alop.outbox.backlog").tag("service", "alop-agreement").tag("status", "DEAD").gauge().value());
    assertEquals(1.0, registry.get("alop.sales.unknown.count").tag("kind", "filing").gauge().value());
    assertEquals(2.0, registry.get("alop.sales.unknown.count").tag("kind", "mortgage").gauge().value());
  }
}
