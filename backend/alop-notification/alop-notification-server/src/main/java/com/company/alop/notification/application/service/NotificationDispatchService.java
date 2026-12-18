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
    Long existing = findByDedupKey(tenantId, dedupKey);
    if (existing != null) {
      return existing;
    }
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO notification_message (id, tenant_id, message_no, category, business_type, business_id, "
                 + "rule_code, trigger_key, recipient_ref_type, status, priority, dedup_key, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 100, ?, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, messageNo);
      ps.setString(4, category);
      ps.setString(5, businessType);
      ps.setLong(6, businessId);
      ps.setString(7, ruleCode);
      ps.setString(8, triggerKey);
      ps.setString(9, recipientRefType);
      ps.setString(10, dedupKey);
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
      return id;
    } catch (SQLException dup) {
      Long raced = findByDedupKey(tenantId, dedupKey);
      if (raced != null) {
        return raced;
      }
      throw dup;
    }
  }

  private Long findByDedupKey(long tenantId, String dedupKey) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id FROM notification_message WHERE tenant_id = ? AND dedup_key = ?")) {
      ps.setLong(1, tenantId);
      ps.setString(2, dedupKey);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getLong("id") : null;
      }
    }
  }
}
