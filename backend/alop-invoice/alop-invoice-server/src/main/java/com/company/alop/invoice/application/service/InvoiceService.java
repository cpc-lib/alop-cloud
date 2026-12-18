package com.company.alop.invoice.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.math.BigDecimal;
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
 * Lock-free, optimistic-CAS Invoice service (INV-001: application -> blue invoice -> red-flush relation).
 */
public class InvoiceService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public InvoiceService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public InvoiceService(DataSource dataSource) {
    this(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }

  public long createApplication(
      long tenantId, String applicationNo, long customerId, String invoiceType,
      String title, BigDecimal requestedAmount) throws SQLException {
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO invoice_application (id, tenant_id, application_no, customer_id, invoice_type, "
                 + "title, requested_amount, status, version) VALUES (?, ?, ?, ?, ?, ?, ?, 'SUBMITTED', 0)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, applicationNo);
      ps.setLong(4, customerId);
      ps.setString(5, invoiceType);
      ps.setString(6, title);
      ps.setBigDecimal(7, requestedAmount);
      ps.executeUpdate();
    }
    return id;
  }

  public long issueBlueInvoice(
      long tenantId, long applicationId, int expectedAppVersion,
      String invoiceNo, String provider, String invoiceType, BigDecimal amount, BigDecimal taxAmount)
      throws SQLException {
    long invoiceId = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE invoice_application SET status = 'ISSUED', version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND status = 'SUBMITTED' AND version = ?")) {
          ps.setLong(1, tenantId);
          ps.setLong(2, applicationId);
          ps.setInt(3, expectedAppVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO invoice (id, tenant_id, invoice_no, application_id, provider, invoice_type, "
                + "blue_or_red, amount, tax_amount, status, issued_at, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 'BLUE', ?, ?, 'ISSUED', ?, 0, ?, ?)")) {
          ps.setLong(1, invoiceId);
          ps.setLong(2, tenantId);
          ps.setString(3, invoiceNo);
          ps.setLong(4, applicationId);
          ps.setString(5, provider);
          ps.setString(6, invoiceType);
          ps.setBigDecimal(7, amount);
          ps.setBigDecimal(8, taxAmount);
          ps.setTimestamp(9, Timestamp.from(now));
          ps.setTimestamp(10, Timestamp.from(now));
          ps.setTimestamp(11, Timestamp.from(now));
          ps.executeUpdate();
        }
        conn.commit();
        committed = true;
        return invoiceId;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public long redFlushInvoice(long tenantId, long originalInvoiceId, int expectedVersion, String redInvoiceNo)
      throws SQLException {
    long redId = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE invoice SET status = 'RED_FLUSHED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'ISSUED' AND blue_or_red = 'BLUE' AND version = ?")) {
          ps.setTimestamp(1, Timestamp.from(now));
          ps.setLong(2, tenantId);
          ps.setLong(3, originalInvoiceId);
          ps.setInt(4, expectedVersion);
          updated = ps.executeUpdate();
        }
        if (updated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO invoice_relation (id, tenant_id, source_invoice_id, target_invoice_id, relation_type) "
                + "VALUES (?, ?, ?, ?, 'RED_FLUSH')")) {
          ps.setLong(1, idGenerator.getAsLong());
          ps.setLong(2, tenantId);
          ps.setLong(3, originalInvoiceId);
          ps.setLong(4, redId);
          ps.executeUpdate();
        }
        conn.commit();
        committed = true;
        return redId;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public String findInvoiceStatus(long tenantId, long invoiceId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement("SELECT status FROM invoice WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, invoiceId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getString("status") : null;
      }
    }
  }
}
