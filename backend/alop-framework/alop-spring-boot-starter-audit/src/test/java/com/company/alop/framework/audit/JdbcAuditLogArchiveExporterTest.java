package com.company.alop.framework.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class JdbcAuditLogArchiveExporterTest {

  @Test
  void enforcesRetentionWindowsAndEmitsVerifiedSha256JsonlArchiveWithoutMutatingTable() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:audarch_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }
    Instant asOf = Instant.parse("2026-12-19T12:00:00Z");
    Instant eightYearsAgo = asOf.minus(Duration.ofDays(2920));
    Instant elevenYearsAgo = asOf.minus(Duration.ofDays(4015));

    JdbcAuditLogWriter writer = new JdbcAuditLogWriter(new AtomicLong(10L)::incrementAndGet);
    writer.append(ds, AuditLogEntry.simple(10L, 1L, "IAM_ROLE", 100L, "ROLE_CREATED", null, "{\"ok\":true}", "init", "tr-1", eightYearsAgo));
    writer.append(ds, AuditLogEntry.simple(10L, 1L, "INVOICE", 101L, "INVOICE_ISSUED", null, "{\"amt\":100}", "inv", "tr-2", eightYearsAgo));
    writer.append(ds, AuditLogEntry.simple(10L, 1L, "INVOICE", 102L, "INVOICE_RED_FLUSHED", null, "{}", "old", "tr-3", elevenYearsAgo));

    JdbcAuditLogArchiveExporter exporter = new JdbcAuditLogArchiveExporter();

    // Premature cutoff (< 7 years) must fail closed
    assertThrows(IllegalArgumentException.class, () -> exporter.exportEligibleJsonl(
        ds, 10L, asOf.minus(Duration.ofDays(365)), asOf, 100, new ByteArrayOutputStream()));

    // Cutoff at 8 years: exports IAM_ROLE (7y policy) + 11y INVOICE (10y policy), retains 8y INVOICE
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    var manifest = exporter.exportEligibleJsonl(ds, 10L, eightYearsAgo, asOf, 100, out);
    byte[] bytes = out.toByteArray();
    String jsonl = new String(bytes, StandardCharsets.UTF_8);

    assertEquals(2, manifest.recordCount());
    assertTrue(jsonl.contains("ROLE_CREATED"));
    assertTrue(jsonl.contains("INVOICE_RED_FLUSHED"));
    assertEquals(false, jsonl.contains("INVOICE_ISSUED"));
    String expectedSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    assertEquals(expectedSha, manifest.sha256Hex());

    // Source audit_log rows remain untouched (read-only export)
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         var rs = st.executeQuery("SELECT COUNT(1) FROM audit_log")) {
      rs.next();
      assertEquals(3, rs.getInt(1));
    }
  }
}
