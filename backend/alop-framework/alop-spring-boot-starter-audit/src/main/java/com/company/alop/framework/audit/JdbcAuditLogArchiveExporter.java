package com.company.alop.framework.audit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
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

    List<AuditLogArchiveRow> rows;
    try (Connection conn = dataSource.getConnection()) {
      Timestamp cutoff = Timestamp.from(archiveCutoff);
      rows = AuditMapperSupport.onConnection(
          conn, mapper -> mapper.selectArchiveBatch(tenantId, cutoff, limit));
    }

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

    for (AuditLogArchiveRow row : rows) {
      String bizType = row.getBusinessType();
      Instant createdAt = row.getCreatedAt().toInstant();
      if (!AuditRetentionPolicy.isEligibleForArchive(bizType, createdAt, asOf)) {
        continue;
      }
      long id = row.getId();
      if (minId == null) minId = id;
      maxId = id;
      String line = toJsonLine(row, id, bizType, createdAt) + "\n";
      digestOut.write(line.getBytes(StandardCharsets.UTF_8));
      count++;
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

  private static String toJsonLine(
      AuditLogArchiveRow row, long id, String bizType, Instant createdAt) {
    StringBuilder sb = new StringBuilder(256);
    sb.append("{\"id\":").append(id);
    sb.append(",\"tenantId\":").append(row.getTenantId());
    appendNullableLong(sb, "operatorId", row.getOperatorId());
    appendNullableLong(sb, "supportSessionId", row.getSupportSessionId());
    sb.append(",\"businessType\":\"").append(esc(bizType)).append('"');
    sb.append(",\"businessId\":").append(row.getBusinessId());
    sb.append(",\"action\":\"").append(esc(row.getAction())).append('"');
    appendNullableString(sb, "beforeSnapshot", row.getBeforeSnapshot());
    appendNullableString(sb, "afterSnapshot", row.getAfterSnapshot());
    appendNullableString(sb, "reason", row.getReason());
    appendNullableString(sb, "ip", row.getIp());
    appendNullableString(sb, "device", row.getDevice());
    appendNullableString(sb, "traceId", row.getTraceId());
    sb.append(",\"createdAt\":\"").append(createdAt).append("\"}");
    return sb.toString();
  }

  private static void appendNullableLong(StringBuilder sb, String key, Long value) {
    sb.append(",\"").append(key).append("\":");
    if (value == null) {
      sb.append("null");
    } else {
      sb.append(value);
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
