package com.company.alop.agreement.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.framework.outbox.OutboxEvent;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Agreement lifecycle service (DRAFT -> SUBMITTED -> SIGNED -> TERMINATING -> CLOSED).
 * Never uses SELECT ... FOR UPDATE.
 */
public class AgreementLifecycleService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(14);

  public AgreementLifecycleService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC(), null, null);
  }

  public AgreementLifecycleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null);
  }

  public AgreementLifecycleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, idGenerator, clock, outboxStore, internalContextProvider, null);
  }

  public AgreementLifecycleService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider,
      JdbcAuditLogWriter auditLogWriter) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
    this.auditLogWriter = auditLogWriter;
  }

  public record AgreementRecord(
      long id, long tenantId, String agreementNo, String agreementType, long customerId,
      long sourceReservationId, String status, int version) {
  }

  public AgreementRecord createDraft(
      long tenantId, String agreementNo, String agreementType, long customerId,
      long quotationVersionId, long reservationId, Instant startTime, Instant endTime,
      String currency, BigDecimal totalAmount, BigDecimal depositAmount) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO agreement (id, tenant_id, agreement_no, agreement_type, customer_id, "
                 + "source_quotation_version_id, source_reservation_id, start_time, end_time, currency, "
                 + "total_amount, deposit_amount, status, expiry_stage, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', 'NONE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, agreementNo.trim());
      ps.setString(4, agreementType.trim());
      ps.setLong(5, customerId);
      ps.setLong(6, quotationVersionId);
      ps.setLong(7, reservationId);
      ps.setTimestamp(8, Timestamp.from(startTime));
      ps.setTimestamp(9, Timestamp.from(endTime));
      ps.setString(10, currency);
      ps.setBigDecimal(11, totalAmount);
      ps.setBigDecimal(12, depositAmount != null ? depositAmount : BigDecimal.ZERO);
      ps.setTimestamp(13, Timestamp.from(now));
      ps.setTimestamp(14, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new AgreementRecord(id, tenantId, agreementNo.trim(), agreementType.trim(),
        customerId, reservationId, "DRAFT", 0);
  }

  public Optional<AgreementRecord> findAgreement(long tenantId, long agreementId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, agreement_no, agreement_type, customer_id, source_reservation_id, status, version "
                 + "FROM agreement WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(new AgreementRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("agreement_no"),
            rs.getString("agreement_type"), rs.getLong("customer_id"),
            rs.getLong("source_reservation_id"), rs.getString("status"), rs.getInt("version")))
            : Optional.empty();
      }
    }
  }

  public void submit(long tenantId, long agreementId, int expectedVersion) throws SQLException {
    transition(tenantId, agreementId, "DRAFT", "SUBMITTED", expectedVersion, false);
  }

  public void sign(long tenantId, long agreementId, int expectedVersion, String requestId) throws SQLException {
    AgreementRecord current = findAgreement(tenantId, agreementId)
        .orElseThrow(() -> new BusinessException(CommonErrors.TENANT_ACCESS_DENIED));
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE agreement SET status = 'SIGNED', sign_time = ?, version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'SUBMITTED' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setTimestamp(2, Timestamp.from(now));
          ps.setLong(3, tenantId);
          ps.setLong(4, agreementId);
          ps.setInt(5, expectedVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO agreement_sign_process (id, tenant_id, agreement_id, reservation_id, process_status, "
                + "asset_commit_status, agreement_commit_status, retry_count, request_id, updated_at) "
                + "VALUES (?, ?, ?, ?, 'COMPLETED', 'PENDING', 'COMMITTED', 0, ?, ?)")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, agreementId);
          ps.setLong(4, current.sourceReservationId());
          ps.setString(5, requestId);
          ps.setTimestamp(6, Timestamp.from(now));
          ps.executeUpdate();
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueueAgreementSigned(conn, tenantId, agreementId, expectedVersion + 1, now);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "AGREEMENT", agreementId, "AGREEMENT_SIGNED",
              "{\"status\":\"SUBMITTED\",\"version\":" + expectedVersion + "}",
              "{\"status\":\"SIGNED\",\"version\":" + (expectedVersion + 1) + "}",
              null, requestId, now));
        }
        conn.commit();
        committed = true;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private void enqueueAgreementSigned(
      Connection conn, long tenantId, long agreementId, long aggregateVersion, Instant now) throws SQLException {
    String agreementNo;
    String agreementType;
    long customerId;
    Instant startTime;
    Instant endTime;
    String currency;
    BigDecimal totalAmount;
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT agreement_no, agreement_type, customer_id, start_time, end_time, currency, total_amount "
            + "FROM agreement WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        agreementNo = rs.getString("agreement_no");
        agreementType = rs.getString("agreement_type");
        customerId = rs.getLong("customer_id");
        startTime = rs.getTimestamp("start_time").toInstant();
        endTime = rs.getTimestamp("end_time").toInstant();
        currency = rs.getString("currency");
        totalAmount = rs.getBigDecimal("total_amount");
      }
    }
    List<String> itemsJson = new ArrayList<>();
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT resource_unit_id, offering_id, start_time, end_time FROM agreement_item "
            + "WHERE tenant_id = ? AND agreement_id = ? ORDER BY id ASC")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          itemsJson.add("{\"resourceUnitId\":" + rs.getLong("resource_unit_id")
              + ",\"offeringId\":" + rs.getLong("offering_id")
              + ",\"startTime\":\"" + rs.getTimestamp("start_time").toInstant()
              + "\",\"endTime\":\"" + rs.getTimestamp("end_time").toInstant() + "\"}");
        }
      }
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"agreement.agreement.signed.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Agreement\",\"aggregateId\":\"" + agreementId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"agreementId\":" + agreementId
        + ",\"agreementNo\":\"" + escapeJson(agreementNo)
        + "\",\"customerId\":" + customerId
        + ",\"agreementType\":\"" + escapeJson(agreementType)
        + "\",\"startTime\":\"" + startTime
        + "\",\"endTime\":\"" + endTime
        + "\",\"currency\":\"" + escapeJson(currency)
        + "\",\"totalAmount\":\"" + totalAmount.toPlainString()
        + "\",\"items\":[" + String.join(",", itemsJson) + "]}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Agreement",
        Long.toString(agreementId), aggregateVersion, "agreement.agreement.signed.v1", "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
  }

  private static String escapeJson(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  public void requestTermination(long tenantId, long agreementId, int expectedVersion) throws SQLException {
    transition(tenantId, agreementId, "SIGNED", "TERMINATING", expectedVersion, false);
  }

  public void close(long tenantId, long agreementId, int expectedVersion) throws SQLException {
    close(tenantId, agreementId, expectedVersion, "NORMAL_EXPIRY");
  }

  public void close(long tenantId, long agreementId, int expectedVersion, String closureReason)
      throws SQLException {
    String reason = (closureReason == null || closureReason.isBlank()) ? "NORMAL_EXPIRY" : closureReason.trim();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE agreement SET status = 'CLOSED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'TERMINATING' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, agreementId);
          ps.setInt(4, expectedVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        if (outboxStore != null && internalContextProvider != null) {
          enqueueAgreementClosed(conn, tenantId, agreementId, expectedVersion + 1, reason, now);
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "AGREEMENT", agreementId, "AGREEMENT_CLOSED",
              "{\"status\":\"TERMINATING\",\"version\":" + expectedVersion + "}",
              "{\"status\":\"CLOSED\",\"version\":" + (expectedVersion + 1) + "}",
              reason, null, now));
        }
        conn.commit();
        committed = true;
      } catch (SQLException | RuntimeException | Error ex) {
        if (!rolledBack) {
          try { conn.rollback(); rolledBack = true; } catch (SQLException rbEx) { ex.addSuppressed(rbEx); }
        }
        throw ex;
      } finally {
        if (committed || rolledBack) {
          try { conn.setAutoCommit(prev); } catch (SQLException ignored) {}
        }
      }
    }
  }

  private void enqueueAgreementClosed(
      Connection conn, long tenantId, long agreementId, long aggregateVersion,
      String closureReason, Instant now) throws SQLException {
    String agreementNo;
    long customerId;
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT agreement_no, customer_id FROM agreement WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, agreementId);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        agreementNo = rs.getString("agreement_no");
        customerId = rs.getLong("customer_id");
      }
    }
    String eventId = "evt-" + UUID.randomUUID();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"agreement.agreement.closed.v1\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"Agreement\",\"aggregateId\":\"" + agreementId
        + "\",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\",\"traceId\":\"" + eventId
        + "\",\"occurredAt\":\"" + now
        + "\",\"data\":{\"agreementId\":" + agreementId
        + ",\"agreementNo\":\"" + escapeJson(agreementNo)
        + "\",\"customerId\":" + customerId
        + ",\"closedAt\":\"" + now
        + "\",\"closureReason\":\"" + escapeJson(closureReason)
        + "\",\"settlementCompleted\":true}}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, "Agreement",
        Long.toString(agreementId), aggregateVersion, "agreement.agreement.closed.v1", "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-agreement", evt);
  }

  private void transition(
      long tenantId, long agreementId, String expectedStatus, String targetStatus,
      int expectedVersion, boolean setSignTime) throws SQLException {
    Instant now = clock.instant();
    String sql = "UPDATE agreement SET status = ?, version = version + 1, updated_at = ? "
        + "WHERE tenant_id = ? AND id = ? AND status = ? AND version = ?";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setString(1, targetStatus);
      ps.setTimestamp(2, Timestamp.from(now));
      ps.setLong(3, tenantId);
      ps.setLong(4, agreementId);
      ps.setString(5, expectedStatus);
      ps.setInt(6, expectedVersion);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }
}
