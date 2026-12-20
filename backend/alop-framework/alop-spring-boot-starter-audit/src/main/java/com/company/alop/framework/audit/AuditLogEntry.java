package com.company.alop.framework.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable append-only audit trail entry aligned with the frozen {@code audit_log} DDL.
 * Snapshot payloads must be valid JSON strings (or {@code null}).
 */
public record AuditLogEntry(
    long tenantId,
    Long operatorId,
    Long supportSessionId,
    String businessType,
    long businessId,
    String action,
    String beforeSnapshotJson,
    String afterSnapshotJson,
    String reason,
    String ip,
    String device,
    String traceId,
    Instant createdAt) {

  public AuditLogEntry {
    if (businessType == null || businessType.isBlank() || businessType.length() > 32) {
      throw new IllegalArgumentException("businessType must be 1..32 chars");
    }
    if (action == null || action.isBlank() || action.length() > 128) {
      throw new IllegalArgumentException("action must be 1..128 chars");
    }
    businessType = businessType.trim();
    action = action.trim();
    reason = truncate(reason, 1024);
    ip = truncate(ip, 64);
    device = truncate(device, 256);
    traceId = truncate(traceId, 128);
    createdAt = Objects.requireNonNullElseGet(createdAt, Instant::now);
  }

  public static AuditLogEntry simple(
      long tenantId,
      Long operatorId,
      String businessType,
      long businessId,
      String action,
      String beforeSnapshotJson,
      String afterSnapshotJson,
      String reason,
      String traceId,
      Instant createdAt) {
    return new AuditLogEntry(
        tenantId, operatorId, null, businessType, businessId, action,
        beforeSnapshotJson, afterSnapshotJson, reason, null, null, traceId, createdAt);
  }

  private static String truncate(String value, int maxLen) {
    if (value == null) {
      return null;
    }
    String clean = value.trim();
    if (clean.isEmpty()) {
      return null;
    }
    return clean.length() > maxLen ? clean.substring(0, maxLen) : clean;
  }
}
