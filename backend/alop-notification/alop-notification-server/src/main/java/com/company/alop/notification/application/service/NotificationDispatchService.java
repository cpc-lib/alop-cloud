package com.company.alop.notification.application.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free idempotent Notification service enforcing NOT-001 (dedup_key idempotency + delivery attempt audit).
 */
public class NotificationDispatchService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public NotificationDispatchService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long enqueueIdempotent(
      long tenantId, String messageNo, String category, String businessType, long businessId,
      String ruleCode, String triggerKey, String recipientRefType, String dedupKey) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      return enqueueIdempotent(
          conn, tenantId, messageNo, category, businessType, businessId,
          ruleCode, triggerKey, recipientRefType, null, null, null, dedupKey);
    }
  }

  public long enqueueIdempotent(
      Connection conn, long tenantId, String messageNo, String category, String businessType,
      long businessId, String ruleCode, String triggerKey, String recipientRefType,
      Long recipientRefId, String businessEventId, String traceId, String dedupKey) throws SQLException {
    Long existing = findByDedupKey(conn, tenantId, dedupKey);
    if (existing != null) {
      return existing;
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    boolean includeOptional = recipientRefId != null || businessEventId != null || traceId != null;
    String sql = includeOptional
        ? "INSERT INTO notification_message (id, tenant_id, message_no, category, business_type, business_id, "
            + "business_event_id, rule_code, trigger_key, recipient_ref_type, recipient_ref_id, "
            + "status, priority, dedup_key, trace_id, created_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 100, ?, ?, ?, ?)"
        : "INSERT INTO notification_message (id, tenant_id, message_no, category, business_type, business_id, "
            + "rule_code, trigger_key, recipient_ref_type, status, priority, dedup_key, created_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 100, ?, ?, ?)";
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
      int i = 1;
      ps.setLong(i++, id);
      ps.setLong(i++, tenantId);
      ps.setString(i++, messageNo);
      ps.setString(i++, category);
      ps.setString(i++, businessType);
      ps.setLong(i++, businessId);
      if (includeOptional) {
        ps.setString(i++, businessEventId);
      }
      ps.setString(i++, ruleCode);
      ps.setString(i++, triggerKey);
      ps.setString(i++, recipientRefType);
      if (includeOptional) {
        if (recipientRefId == null) {
          ps.setNull(i++, java.sql.Types.BIGINT);
        } else {
          ps.setLong(i++, recipientRefId);
        }
      }
      ps.setString(i++, dedupKey);
      if (includeOptional) {
        ps.setString(i++, traceId);
      }
      ps.setTimestamp(i++, Timestamp.from(now));
      ps.setTimestamp(i++, Timestamp.from(now));
      ps.executeUpdate();
      return id;
    } catch (SQLException dup) {
      Long raced = findByDedupKey(conn, tenantId, dedupKey);
      if (raced != null) {
        return raced;
      }
      throw dup;
    }
  }

  private Long findByDedupKey(Connection conn, long tenantId, String dedupKey) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT id FROM notification_message WHERE tenant_id = ? AND dedup_key = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, dedupKey);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong("id") : null;
      }
    }
  }
}
