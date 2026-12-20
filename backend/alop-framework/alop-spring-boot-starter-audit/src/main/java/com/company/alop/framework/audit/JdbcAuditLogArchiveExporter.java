package com.company.alop.framework.audit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Strictly read-only JSONL exporter for immutable {@code audit_log} cold archival.
 * Enforces {@link AuditRetentionPolicy} before exporting and computes a streaming SHA-256 manifest
 * digest for WORM object storage verification. Never executes {@code UPDATE} or {@code DELETE}.
 */
public final class JdbcAuditLogArchiveExporter {

  public record ArchiveManifest(
      int recordCount,
      Long minId,
      Long maxId,
      Instant archiveCutoff,
      Instant exportedAt,
      String sha256Hex) {
  }

  public ArchiveManifest exportEligibleJsonl(
      DataSource dataSource,
      Long tenantId,
      Instant archiveCutoff,
      Instant asOf,
      int batchSize,
      OutputStream outputStream) throws SQLException, IOException {
    Objects.requireNonNull(dataSource, "dataSource must not be null");
    Objects.requireNonNull(archiveCutoff, "archiveCutoff must not be null");
    Objects.requireNonNull(asOf, "asOf must not be null");
    Objects.requireNonNull(outputStream, "outputStream must not be null");

    Instant maxAllowedCutoff = asOf.minus(Duration.ofDays(AuditRetentionPolicy.MIN_RETENTION_DAYS));
    if (archiveCutoff.isAfter(maxAllowedCutoff)) {
      throw new IllegalArgumentException(
          "archiveCutoff violates minimum retention period of " + AuditRetentionPolicy.MIN_RETENTION_DAYS + " days");
    }
    int limit = Math.max(1, Math.min(batchSize, 10_000));

    String sql = tenantId != null
        ? "SELECT id, tenant_id, operator_id, support_session_id, business_type, business_id, action, "
            + "before_snapshot, after_snapshot, reason, ip, device, trace_id, created_at "
            + "FROM audit_log WHERE tenant_id = ? AND created_at <= ? ORDER BY id ASC LIMIT ?"
        : "SELECT id, tenant_id, operator_id, support_session_id, business_type, business_id, action, "
            + "before_snapshot, after_snapshot, reason, ip, device, trace_id, created_at "
            + "FROM audit_log WHERE created_at <= ? ORDER BY id ASC LIMIT ?";

    MessageDigest md;
    try {
      md = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
    DigestOutputStream digestOut = new DigestOutputStream(outputStream, md);
    int count = 0;
    Long minId = null;
    Long maxId = null;

    try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
      int idx = 1;
      if (tenantId != null) {
        ps.setLong(idx++, tenantId);
      }
      ps.setTimestamp(idx++, Timestamp.from(archiveCutoff));
      ps.setInt(idx, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          String bizType = rs.getString("business_type");
          Instant createdAt = rs.getTimestamp("created_at").toInstant();
          if (!AuditRetentionPolicy.isEligibleForArchive(bizType, createdAt, asOf)) {
            continue;
          }
          long id = rs.getLong("id");
          if (minId == null) minId = id;
          maxId = id;
          String line = toJsonLine(rs, id, bizType, createdAt) + "\n";
          digestOut.write(line.getBytes(StandardCharsets.UTF_8));
          count++;
        }
      }
    }
    digestOut.flush();
    return new ArchiveManifest(
        count, minId, maxId, archiveCutoff, asOf, HexFormat.of().formatHex(md.digest()));
  }

  /** Exports eligible rows read-only and uploads non-empty batches to an append-only archive sink. */
  public java.util.Optional<AuditArchiveSink.StoredArchive> exportAndArchive(
      DataSource dataSource,
      Long tenantId,
      Instant archiveCutoff,
      Instant asOf,
      int batchSize,
      String keyPrefix,
      AuditArchiveSink sink) throws SQLException, IOException {
    Objects.requireNonNull(sink, "sink must not be null");
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    ArchiveManifest manifest = exportEligibleJsonl(dataSource, tenantId, archiveCutoff, asOf, batchSize, buffer);
    if (manifest.recordCount() <= 0) {
      return java.util.Optional.empty();
    }
    return java.util.Optional.of(sink.store(keyPrefix, buffer.toByteArray(), manifest));
  }

  private static String toJsonLine(ResultSet rs, long id, String bizType, Instant createdAt) throws SQLException {
    StringBuilder sb = new StringBuilder(256);
    sb.append("{\"id\":").append(id);
    sb.append(",\"tenantId\":").append(rs.getLong("tenant_id"));
    appendNullableLong(sb, "operatorId", rs, "operator_id");
    appendNullableLong(sb, "supportSessionId", rs, "support_session_id");
    sb.append(",\"businessType\":\"").append(esc(bizType)).append('"');
    sb.append(",\"businessId\":").append(rs.getLong("business_id"));
    sb.append(",\"action\":\"").append(esc(rs.getString("action"))).append('"');
    appendNullableString(sb, "beforeSnapshot", rs.getString("before_snapshot"));
    appendNullableString(sb, "afterSnapshot", rs.getString("after_snapshot"));
    appendNullableString(sb, "reason", rs.getString("reason"));
    appendNullableString(sb, "ip", rs.getString("ip"));
    appendNullableString(sb, "device", rs.getString("device"));
    appendNullableString(sb, "traceId", rs.getString("trace_id"));
    sb.append(",\"createdAt\":\"").append(createdAt).append("\"}");
    return sb.toString();
  }

  private static void appendNullableLong(StringBuilder sb, String key, ResultSet rs, String col) throws SQLException {
    long val = rs.getLong(col);
    sb.append(",\"").append(key).append("\":");
    if (rs.wasNull()) {
      sb.append("null");
    } else {
      sb.append(val);
    }
  }

  private static void appendNullableString(StringBuilder sb, String key, String val) {
    sb.append(",\"").append(key).append("\":");
    if (val == null) {
      sb.append("null");
    } else {
      sb.append('"').append(esc(val)).append('"');
    }
  }

  private static String esc(String raw) {
    if (raw == null) return "";
    StringBuilder out = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '"' -> out.append("\\\"");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
          else out.append(c);
        }
      }
    }
    return out.toString();
  }
}
