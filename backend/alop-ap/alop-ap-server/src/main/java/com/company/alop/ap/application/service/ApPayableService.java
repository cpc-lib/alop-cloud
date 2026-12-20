package com.company.alop.ap.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS AP Payable service enforcing AP-001 (payout cannot exceed payable).
 */
public class ApPayableService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition AP_NOT_FOUND =
      new ErrorDefinition("AP_RESOURCE_NOT_FOUND", 404, false, "AP resource not found");

  public record SupplierView(
      long id, long tenantId, String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String status, int version) {}

  public record PayableView(
      long id, long tenantId, String payableNo, long supplierId, String sourceType, long sourceId,
      String currency, BigDecimal payableAmount, BigDecimal paidAmount, BigDecimal outstandingAmount,
      LocalDate dueDate, String status, int version) {}

  public record PaymentRequestItemCmd(long payableId, BigDecimal amount) {}

  public record PaymentRequestView(
      long id, long tenantId, String requestNo, long supplierId,
      String currency, BigDecimal requestedAmount, String status, int version) {}

  public record PayoutOrderView(
      String payoutNo, long paymentRequestId, long supplierId,
      String currency, BigDecimal amount, String status, Instant succeededAt) {}

  public ApPayableService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public ApPayableService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  public long createPayable(
      long tenantId, String payableNo, long supplierId, String sourceType, long sourceId,
      String currency, BigDecimal amount, LocalDate dueDate) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO payable (id, tenant_id, payable_no, supplier_id, source_type, source_id, currency, "
                 + "original_amount, adjustment_amount, payable_amount, paid_amount, outstanding_amount, "
                 + "due_date, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 0, ?, ?, 'OPEN', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, payableNo);
      ps.setLong(4, supplierId);
      ps.setString(5, sourceType);
      ps.setLong(6, sourceId);
      ps.setString(7, currency);
      ps.setBigDecimal(8, amount);
      ps.setBigDecimal(9, amount);
      ps.setBigDecimal(10, amount);
      ps.setDate(11, Date.valueOf(dueDate));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.setTimestamp(13, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public void recordPayout(long tenantId, long payableId, int expectedVersion, BigDecimal payoutAmount)
      throws SQLException {
    if (payoutAmount == null || payoutAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE payable SET paid_amount = paid_amount + ?, outstanding_amount = outstanding_amount - ?, "
                + "status = CASE WHEN outstanding_amount - ? = 0 THEN 'PAID' ELSE 'PARTIAL' END, "
                + "version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND version = ? AND outstanding_amount >= ?")) {
          ps.setBigDecimal(1, payoutAmount);
          ps.setBigDecimal(2, payoutAmount);
          ps.setBigDecimal(3, payoutAmount);
          ps.setTimestamp(4, Timestamp.from(now));
          ps.setLong(5, tenantId);
          ps.setLong(6, payableId);
          ps.setInt(7, expectedVersion);
          ps.setBigDecimal(8, payoutAmount);
          if (ps.executeUpdate() != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "AP_PAYABLE", payableId, "PAYOUT",
              "{\"version\":" + expectedVersion + "}",
              "{\"payoutAmount\":\"" + payoutAmount.toPlainString() + "\",\"version\":" + (expectedVersion + 1) + "}",
              "payable payout recorded", null, now));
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

  public BigDecimal findOutstanding(long tenantId, long payableId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement("SELECT outstanding_amount FROM payable WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, payableId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getBigDecimal("outstanding_amount") : null;
      }
    }
  }

  public List<SupplierView> listSuppliers(long tenantId) throws SQLException {
    List<SupplierView> items = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, supplier_no, supplier_name, supplier_type, tax_no, bank_name, status, version "
                 + "FROM supplier WHERE tenant_id = ? ORDER BY id DESC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          items.add(new SupplierView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("supplier_no"),
              rs.getString("supplier_name"), rs.getString("supplier_type"),
              rs.getString("tax_no"), rs.getString("bank_name"),
              rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return items;
  }

  public SupplierView createSupplier(
      long tenantId, String supplierNo, String supplierName, String supplierType,
      String taxNo, String bankName, String bankAccountToken) throws SQLException {
    if (supplierName == null || supplierName.isBlank() || supplierType == null || supplierType.isBlank()) {
      throw new IllegalArgumentException("supplierName and supplierType must not be blank");
    }
    long id = idGenerator.getAsLong();
    String resolvedNo = (supplierNo == null || supplierNo.isBlank()) ? "SUP-" + id : supplierNo.trim();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO supplier (id, tenant_id, supplier_no, supplier_name, supplier_type, tax_no, "
                 + "bank_name, bank_account_ciphertext, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, resolvedNo);
      ps.setString(4, supplierName.trim());
      ps.setString(5, supplierType.trim());
      ps.setString(6, taxNo);
      ps.setString(7, bankName);
      ps.setString(8, bankAccountToken);
      ps.setTimestamp(9, Timestamp.from(now));
      ps.setTimestamp(10, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new SupplierView(id, tenantId, resolvedNo, supplierName.trim(), supplierType.trim(),
        taxNo, bankName, "ACTIVE", 0);
  }

  public List<PayableView> listPayables(long tenantId, Long supplierId, String status) throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, payable_no, supplier_id, source_type, source_id, currency, "
            + "payable_amount, paid_amount, outstanding_amount, due_date, status, version "
            + "FROM payable WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (supplierId != null) {
      sql.append(" AND supplier_id = ?");
      params.add(supplierId);
    }
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      params.add(status.trim());
    }
    sql.append(" ORDER BY id DESC");
    List<PayableView> items = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          items.add(new PayableView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("payable_no"),
              rs.getLong("supplier_id"), rs.getString("source_type"), rs.getLong("source_id"),
              rs.getString("currency"), rs.getBigDecimal("payable_amount"),
              rs.getBigDecimal("paid_amount"), rs.getBigDecimal("outstanding_amount"),
              rs.getDate("due_date").toLocalDate(), rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return items;
  }

  public PaymentRequestView createPaymentRequest(
      long tenantId, String currency, List<PaymentRequestItemCmd> items) throws SQLException {
    if (currency == null || currency.isBlank() || items == null || items.isEmpty()) {
      throw new IllegalArgumentException("currency and items must not be empty");
    }
    String resolvedCurrency = currency.trim().toUpperCase();
    Instant now = clock.instant();
    long requestId = idGenerator.getAsLong();
    String requestNo = "APR-" + requestId;

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        Long supplierId = null;
        BigDecimal total = BigDecimal.ZERO;
        for (PaymentRequestItemCmd item : items) {
          if (item.amount() == null || item.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("payment item amount must be positive");
          }
          try (PreparedStatement sel = conn.prepareStatement(
              "SELECT supplier_id, outstanding_amount FROM payable WHERE tenant_id = ? AND id = ?")) {
            sel.setLong(1, tenantId);
            sel.setLong(2, item.payableId());
            try (ResultSet rs = sel.executeQuery()) {
              if (!rs.next()) {
                throw new BusinessException(AP_NOT_FOUND);
              }
              long rowSupplier = rs.getLong("supplier_id");
              if (supplierId == null) {
                supplierId = rowSupplier;
              } else if (supplierId != rowSupplier) {
                throw new IllegalArgumentException("All payables in a payment request must share the same supplier");
              }
              if (rs.getBigDecimal("outstanding_amount").compareTo(item.amount()) < 0) {
                throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
              }
            }
          }
          total = total.add(item.amount());
        }

        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO payment_request (id, tenant_id, request_no, supplier_id, currency, requested_amount, "
                + "status, version, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 'SUBMITTED', 0, ?, ?)")) {
          ps.setLong(1, requestId);
          ps.setLong(2, tenantId);
          ps.setString(3, requestNo);
          ps.setLong(4, supplierId);
          ps.setString(5, resolvedCurrency);
          ps.setBigDecimal(6, total);
          ps.setTimestamp(7, Timestamp.from(now));
          ps.setTimestamp(8, Timestamp.from(now));
          ps.executeUpdate();
        }
        for (PaymentRequestItemCmd item : items) {
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO payment_request_item (id, tenant_id, payment_request_id, payable_id, amount) "
                  + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, requestId);
            ps.setLong(4, item.payableId());
            ps.setBigDecimal(5, item.amount());
            ps.executeUpdate();
          }
        }
        conn.commit();
        committed = true;
        return new PaymentRequestView(
            requestId, tenantId, requestNo, supplierId, resolvedCurrency, total, "SUBMITTED", 0);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) {
          conn.setAutoCommit(prev);
        }
      }
    }
  }

  public PayoutOrderView executePaymentRequest(long tenantId, long paymentRequestId) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        String status = null;
        int version = 0;
        long supplierId = 0L;
        String currency = null;
        BigDecimal requestedAmount = null;
        try (PreparedStatement sel = conn.prepareStatement(
            "SELECT supplier_id, currency, requested_amount, status, version "
                + "FROM payment_request WHERE tenant_id = ? AND id = ?")) {
          sel.setLong(1, tenantId);
          sel.setLong(2, paymentRequestId);
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              throw new BusinessException(AP_NOT_FOUND);
            }
            supplierId = rs.getLong("supplier_id");
            currency = rs.getString("currency");
            requestedAmount = rs.getBigDecimal("requested_amount");
            status = rs.getString("status");
            version = rs.getInt("version");
          }
        }
        if ("EXECUTED".equals(status)) {
          conn.rollback();
          rolledBack = true;
          return new PayoutOrderView(
              "PAYOUT-" + paymentRequestId, paymentRequestId, supplierId, currency, requestedAmount, "SUCCESS", now);
        }
        if (!"SUBMITTED".equals(status) && !"APPROVED".equals(status)) {
          conn.rollback();
          rolledBack = true;
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE payment_request SET status = 'EXECUTED', version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status IN ('SUBMITTED', 'APPROVED') AND version = ?")) {
          upd.setTimestamp(1, Timestamp.from(now));
          upd.setLong(2, tenantId);
          upd.setLong(3, paymentRequestId);
          upd.setInt(4, version);
          if (upd.executeUpdate() != 1) {
            conn.rollback();
            rolledBack = true;
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }

        List<PaymentRequestItemCmd> items = new ArrayList<>();
        try (PreparedStatement selItems = conn.prepareStatement(
            "SELECT payable_id, amount FROM payment_request_item WHERE tenant_id = ? AND payment_request_id = ?")) {
          selItems.setLong(1, tenantId);
          selItems.setLong(2, paymentRequestId);
          try (ResultSet rs = selItems.executeQuery()) {
            while (rs.next()) {
              items.add(new PaymentRequestItemCmd(rs.getLong("payable_id"), rs.getBigDecimal("amount")));
            }
          }
        }
        for (PaymentRequestItemCmd item : items) {
          int payableVersion;
          try (PreparedStatement selPay = conn.prepareStatement(
              "SELECT version FROM payable WHERE tenant_id = ? AND id = ?")) {
            selPay.setLong(1, tenantId);
            selPay.setLong(2, item.payableId());
            try (ResultSet rs = selPay.executeQuery()) {
              if (!rs.next()) {
                throw new BusinessException(AP_NOT_FOUND);
              }
              payableVersion = rs.getInt("version");
            }
          }
          try (PreparedStatement payUpd = conn.prepareStatement(
              "UPDATE payable SET paid_amount = paid_amount + ?, outstanding_amount = outstanding_amount - ?, "
                  + "status = CASE WHEN outstanding_amount - ? = 0 THEN 'PAID' ELSE 'PARTIAL' END, "
                  + "version = version + 1, updated_at = ? "
                  + "WHERE tenant_id = ? AND id = ? AND version = ? AND outstanding_amount >= ?")) {
            payUpd.setBigDecimal(1, item.amount());
            payUpd.setBigDecimal(2, item.amount());
            payUpd.setBigDecimal(3, item.amount());
            payUpd.setTimestamp(4, Timestamp.from(now));
            payUpd.setLong(5, tenantId);
            payUpd.setLong(6, item.payableId());
            payUpd.setInt(7, payableVersion);
            payUpd.setBigDecimal(8, item.amount());
            if (payUpd.executeUpdate() != 1) {
              conn.rollback();
              rolledBack = true;
              throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
            }
          }
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "AP_PAYMENT_REQUEST", paymentRequestId, "EXECUTE",
              "{\"status\":\"" + status + "\",\"version\":" + version + "}",
              "{\"status\":\"EXECUTED\",\"amount\":\"" + requestedAmount.toPlainString()
                  + "\",\"currency\":\"" + currency + "\",\"version\":" + (version + 1) + "}",
              "payment request executed", null, now));
        }
        conn.commit();
        committed = true;
        return new PayoutOrderView(
            "PAYOUT-" + paymentRequestId, paymentRequestId, supplierId, currency, requestedAmount, "SUCCESS", now);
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

  /** Reconciles {@code UNKNOWN} AP payment requests outside DB TX; never blind-retries or fabricates {@code EXECUTED}. */
  public int reconcileUnknownPayouts(ApPayoutQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<Object[]> rows = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, request_no, version FROM payment_request "
                 + "WHERE status = 'UNKNOWN' ORDER BY id ASC LIMIT ?")) {
      ps.setInt(1, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          rows.add(new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4)});
        }
      }
    }
    int resolved = 0;
    Instant now = clock.instant();
    for (Object[] r : rows) {
      long tenantId = (long) r[0];
      long reqId = (long) r[1];
      String reqNo = (String) r[2];
      int version = (int) r[3];
      ApPayoutQueryPort.PayoutQueryOutcome outcome = port.queryPayout(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase();
      boolean succeeded = "EXECUTED".equals(norm) || "SUCCEEDED".equals(norm);
      if (!succeeded && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      String targetStatus = succeeded ? "EXECUTED" : norm;
      try (Connection conn = dataSource.getConnection()) {
        boolean prev = conn.getAutoCommit();
        conn.setAutoCommit(false);
        boolean committed = false;
        boolean rolledBack = false;
        try {
          int updated;
          try (PreparedStatement upd = conn.prepareStatement(
              "UPDATE payment_request SET status = ?, version = version + 1, updated_at = ? "
                  + "WHERE tenant_id = ? AND id = ? AND status = 'UNKNOWN' AND version = ?")) {
            upd.setString(1, targetStatus);
            upd.setTimestamp(2, Timestamp.from(now));
            upd.setLong(3, tenantId);
            upd.setLong(4, reqId);
            upd.setInt(5, version);
            updated = upd.executeUpdate();
          }
          if (updated == 1 && succeeded) {
            List<PaymentRequestItemCmd> items = new ArrayList<>();
            try (PreparedStatement selItems = conn.prepareStatement(
                "SELECT payable_id, amount FROM payment_request_item WHERE tenant_id = ? AND payment_request_id = ?")) {
              selItems.setLong(1, tenantId);
              selItems.setLong(2, reqId);
              try (ResultSet rs = selItems.executeQuery()) {
                while (rs.next()) {
                  items.add(new PaymentRequestItemCmd(rs.getLong("payable_id"), rs.getBigDecimal("amount")));
                }
              }
            }
            for (PaymentRequestItemCmd item : items) {
              try (PreparedStatement payUpd = conn.prepareStatement(
                  "UPDATE payable SET paid_amount = paid_amount + ?, outstanding_amount = outstanding_amount - ?, "
                      + "status = CASE WHEN outstanding_amount - ? = 0 THEN 'PAID' ELSE 'PARTIAL' END, "
                      + "version = version + 1, updated_at = ? "
                      + "WHERE tenant_id = ? AND id = ? AND outstanding_amount >= ?")) {
                payUpd.setBigDecimal(1, item.amount());
                payUpd.setBigDecimal(2, item.amount());
                payUpd.setBigDecimal(3, item.amount());
                payUpd.setTimestamp(4, Timestamp.from(now));
                payUpd.setLong(5, tenantId);
                payUpd.setLong(6, item.payableId());
                payUpd.setBigDecimal(7, item.amount());
                if (payUpd.executeUpdate() != 1) {
                  throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
                }
              }
            }
          }
          if (updated == 1) {
            if (auditLogWriter != null) {
              auditLogWriter.append(conn, AuditLogEntry.simple(
                  tenantId, null, "AP_PAYMENT_REQUEST", reqId, "RECONCILE_UNKNOWN",
                  "{\"status\":\"UNKNOWN\",\"version\":" + version + "}",
                  "{\"status\":\"" + targetStatus + "\",\"version\":" + (version + 1) + "}",
                  "unknown payout reconciled via provider query", null, now));
            }
            conn.commit();
            committed = true;
            resolved++;
          } else {
            conn.rollback();
            rolledBack = true;
          }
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
    return resolved;
  }
}
