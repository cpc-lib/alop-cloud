package com.company.alop.framework.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class JdbcAuditLogWriterTest {

  @Test
  void appendsAllImmutableAuditColumnsAndValidatesInputBounds() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:audit_writer_" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE audit_log ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, "
          + "support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, "
          + "action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, "
          + "reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, "
          + "trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(500L);
    JdbcAuditLogWriter writer = new JdbcAuditLogWriter(ids::incrementAndGet);
    long id = writer.append(ds, new AuditLogEntry(
        10L, 99L, 7L, "TENANT", 10L, "TENANT_SUSPEND",
        "{\"status\":\"ACTIVE\"}", "{\"status\":\"SUSPENDED\"}",
        "overdue invoice", "10.0.0.1", "Mozilla/5.0", "trace-1",
        Instant.parse("2026-12-19T12:00:00Z")));
    assertEquals(501L, id);

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT tenant_id, operator_id, support_session_id, business_type, action, reason, ip, trace_id FROM audit_log WHERE id = 501")) {
      assertTrue(rs.next());
      assertEquals(10L, rs.getLong("tenant_id"));
      assertEquals(99L, rs.getLong("operator_id"));
      assertEquals(7L, rs.getLong("support_session_id"));
      assertEquals("TENANT", rs.getString("business_type"));
      assertEquals("TENANT_SUSPEND", rs.getString("action"));
      assertEquals("overdue invoice", rs.getString("reason"));
      assertEquals("10.0.0.1", rs.getString("ip"));
      assertEquals("trace-1", rs.getString("trace_id"));
    }

    assertThrows(IllegalArgumentException.class,
        () -> AuditLogEntry.simple(10L, 1L, "", 1L, "ACT", null, null, null, null, Instant.now()));
    assertThrows(IllegalArgumentException.class,
        () -> AuditLogEntry.simple(10L, 1L, "TENANT", 1L, " ", null, null, null, null, Instant.now()));
  }
}
