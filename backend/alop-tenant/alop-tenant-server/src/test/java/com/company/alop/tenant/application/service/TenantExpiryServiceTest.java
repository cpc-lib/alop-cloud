package com.company.alop.tenant.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class TenantExpiryServiceTest {

  @Test
  void expiresOnlyOverdueActiveTenantsViaOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:texp_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tenant (id BIGINT PRIMARY KEY, status VARCHAR(32) NOT NULL, expires_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO tenant VALUES (1, 'ACTIVE', TIMESTAMP '2026-12-18 00:00:00', 0, TIMESTAMP '2026-01-01 00:00:00')");
      st.execute("INSERT INTO tenant VALUES (2, 'ACTIVE', TIMESTAMP '2026-12-25 00:00:00', 0, TIMESTAMP '2026-01-01 00:00:00')");
      st.execute("INSERT INTO tenant VALUES (3, 'ACTIVE', NULL, 0, TIMESTAMP '2026-01-01 00:00:00')");
      st.execute("INSERT INTO tenant VALUES (4, 'SUSPENDED', TIMESTAMP '2026-12-01 00:00:00', 0, TIMESTAMP '2026-01-01 00:00:00')");
    }

    TenantExpiryService svc = new TenantExpiryService(
        ds, Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC));
    assertEquals(1, svc.expireOverdueTenants(10));
    // Re-running is idempotent
    assertEquals(0, svc.expireOverdueTenants(10));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT id, status, version FROM tenant ORDER BY id ASC")) {
      rs.next(); assertEquals("EXPIRED", rs.getString("status")); assertEquals(1, rs.getInt("version"));
      rs.next(); assertEquals("ACTIVE", rs.getString("status")); assertEquals(0, rs.getInt("version"));
      rs.next(); assertEquals("ACTIVE", rs.getString("status")); assertEquals(0, rs.getInt("version"));
      rs.next(); assertEquals("SUSPENDED", rs.getString("status")); assertEquals(0, rs.getInt("version"));
    }
  }
}
