package com.company.alop.framework.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class S3WormAuditArchiveSinkTest {

  private record PutCapture(URI uri, Map<String, String> headers, byte[] body) {}

  @Test
  void rejectsUnconfiguredOrChangeMeAndUploadsComplianceWormDataAndManifest() throws Exception {
    Instant asOf = Instant.parse("2026-12-20T00:00:00Z");
    S3WormAuditArchiveSink unconf = new S3WormAuditArchiveSink(
        "https://minio.internal", "us-east-1", "alop-audit-worm", "CHANGE_ME", "CHANGE_ME",
        3650, Duration.ofSeconds(5), Clock.fixed(asOf, ZoneOffset.UTC));
    assertFalse(unconf.isConfigured());
    JdbcAuditLogArchiveExporter.ArchiveManifest dummyManifest =
        new JdbcAuditLogArchiveExporter.ArchiveManifest(1, 1L, 1L, asOf.minus(Duration.ofDays(4000)), asOf, "abc");
    assertThrows(IllegalStateException.class, () -> unconf.store("t10", "{}".getBytes(StandardCharsets.UTF_8), dummyManifest));

    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:worm_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot VARCHAR(4000) NULL, after_snapshot VARCHAR(4000) NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO audit_log VALUES (101, 10, 7, NULL, 'INVOICE', 501, 'ISSUE', NULL, '{}', 'ok', NULL, NULL, 'tr-1', TIMESTAMP '"
          + Timestamp.from(asOf.minus(Duration.ofDays(4000))) + "')");
    }

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    JdbcAuditLogArchiveExporter.ArchiveManifest manifest = new JdbcAuditLogArchiveExporter()
        .exportEligibleJsonl(ds, 10L, asOf.minus(Duration.ofDays(3650)), asOf, 100, out);
    byte[] payload = out.toByteArray();

    List<PutCapture> captures = new ArrayList<>();
    S3WormAuditArchiveSink sink = new S3WormAuditArchiveSink(
        "https://minio.internal:9000", "us-east-1", "alop-audit-worm", "AKIAEXAMPLE", "SECRETEXAMPLE",
        100, // deliberately too low: must clamp up to MIN_RETENTION_DAYS (2555)
        Duration.ofSeconds(5),
        Clock.fixed(asOf, ZoneOffset.UTC),
        (uri, headers, body, timeout) -> {
          captures.add(new PutCapture(uri, headers, body));
          return 200;
        });
    assertTrue(sink.isConfigured());
    AuditArchiveSink.StoredArchive stored = sink.store("tenant-10", payload, manifest);
    assertEquals("tenant-10/audit-101-101.jsonl", stored.dataObjectKey());
    assertEquals("tenant-10/audit-101-101.manifest.json", stored.manifestObjectKey());
    assertEquals(asOf.plus(Duration.ofDays(AuditRetentionPolicy.MIN_RETENTION_DAYS)).toString(), stored.retentionUntilIso());
    assertEquals(2, captures.size());

    PutCapture dataPut = captures.get(0);
    assertEquals("https://minio.internal:9000/alop-audit-worm/tenant-10/audit-101-101.jsonl", dataPut.uri().toString());
    assertEquals("COMPLIANCE", dataPut.headers().get("x-amz-object-lock-mode"));
    assertEquals(stored.retentionUntilIso(), dataPut.headers().get("x-amz-object-lock-retain-until-date"));
    String expectedSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
    assertEquals(expectedSha, dataPut.headers().get("x-amz-content-sha256"));
    assertTrue(dataPut.headers().get("authorization").startsWith("AWS4-HMAC-SHA256 Credential=AKIAEXAMPLE/20261220/us-east-1/s3/aws4_request"));

    String manifestJson = new String(captures.get(1).body(), StandardCharsets.UTF_8);
    assertTrue(manifestJson.contains("\"sha256Hex\":\"" + expectedSha + "\""));
    assertTrue(manifestJson.contains("\"objectLockMode\":\"COMPLIANCE\""));

    // Tampered payload rejected before upload
    assertThrows(IllegalArgumentException.class,
        () -> sink.store("tenant-10", "tampered".getBytes(StandardCharsets.UTF_8), manifest));

    // Non-2xx remote response fails closed
    S3WormAuditArchiveSink failing = new S3WormAuditArchiveSink(
        "https://minio.internal:9000", "us-east-1", "alop-audit-worm", "AKIAEXAMPLE", "SECRETEXAMPLE",
        3650, Duration.ofSeconds(5), Clock.fixed(asOf, ZoneOffset.UTC), (uri, h, b, t) -> 403);
    assertThrows(IllegalStateException.class, () -> failing.store("tenant-10", payload, manifest));
  }
}
