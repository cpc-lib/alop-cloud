package com.company.alop.finance.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Finance Allocation & Double-Entry Ledger service (FIN-001).
 * Atomically updates collection_record + receivable via CAS and writes payment_allocation +
 * balanced accounting_entry/accounting_line (DEBIT == CREDIT) in one local JDBC transaction.
 */
public class FinanceAllocationService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition FINANCE_NOT_FOUND =
      new ErrorDefinition("FINANCE_RESOURCE_NOT_FOUND", 404, false, "Finance resource not found");

  public static final ErrorDefinition INSUFFICIENT_REFUNDABLE_AMOUNT =
      new ErrorDefinition("INSUFFICIENT_REFUNDABLE_AMOUNT", 409, false, "Refundable amount is insufficient");

  public static final ErrorDefinition INVOICE_QUOTA_EXCEEDED =
      new ErrorDefinition("INVOICE_QUOTA_EXCEEDED", 409, false, "Invoiceable quota exceeded");

  public record ReceivableView(
      long id, long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal receivableAmount, BigDecimal allocatedAmount,
      BigDecimal outstandingAmount, String status, int version) {}

  public record PaymentTargetItemCmd(String businessType, long businessId, BigDecimal requestedAmount) {}

  public record QuotedTargetView(
      String businessType, long businessId, String businessNo, String chargeType,
      BigDecimal outstandingAmount, BigDecimal allowedPayAmount) {}

  public record PaymentTargetQuoteView(
      long customerId, String currency, BigDecimal totalAmount, String quoteVersion,
      List<QuotedTargetView> targets) {}

  public record RefundReservationTargetView(String targetType, long targetId, BigDecimal reservedAmount) {}

  public record RefundReservationView(
      String reservationNo, BigDecimal reservedAmount, String currency, String status,
      List<RefundReservationTargetView> targets) {}

  public record InvoiceEligibilityView(
      long allocationId, boolean eligible, BigDecimal allocatedAmount,
      BigDecimal reservedAmount, BigDecimal availableAmount) {}

  public record InvoiceQuotaReservationView(
      long id, long allocationId, long invoiceApplicationId, BigDecimal reservedAmount, String status) {}

  public record ReconciliationBatchView(
      long id, String batchNo, String channel, LocalDate statementDate, String status,
      long matchedCount, long exceptionCount) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(12);

  public FinanceAllocationService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public FinanceAllocationService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null, null);
  }

  public FinanceAllocationService(
      DataSource dataSource,
      LongSupplier idGenerator,
      Clock clock,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(dataSource, idGenerator, clock, outboxStore, internalContextProvider, null);
  }

  public FinanceAllocationService(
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

  public long createReceivable(
      long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal amount) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO receivable (id, tenant_id, receivable_no, customer_id, agreement_id, bill_id, "
                 + "charge_type, due_date, original_amount, adjustment_amount, receivable_amount, "
                 + "allocated_amount, outstanding_amount, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 0, ?, 'OPEN', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, receivableNo);
      ps.setLong(4, customerId);
      ps.setLong(5, agreementId);
      ps.setLong(6, billId);
      ps.setString(7, chargeType);
      ps.setDate(8, Date.valueOf(dueDate));
      ps.setBigDecimal(9, amount);
      ps.setBigDecimal(10, amount);
      ps.setBigDecimal(11, amount);
      ps.setTimestamp(12, Timestamp.from(now));
      ps.setTimestamp(13, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public long createCollection(
      long tenantId, String collectionNo, long customerId, String sourceType, long sourceId,
      String currency, BigDecimal amount) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO collection_record (id, tenant_id, collection_no, customer_id, collection_type, "
                + "source_type, source_id, currency, amount, allocated_amount, unallocated_amount, "
                + "collection_date, status, version) "
                + "VALUES (?, ?, ?, ?, 'RECEIPT', ?, ?, ?, ?, 0, ?, ?, 'OPEN', 0)")) {
          ps.setLong(1, id);
          ps.setLong(2, tenantId);
          ps.setString(3, collectionNo);
          ps.setLong(4, customerId);
          ps.setString(5, sourceType);
          ps.setLong(6, sourceId);
          ps.setString(7, currency);
          ps.setBigDecimal(8, amount);
          ps.setBigDecimal(9, amount);
          ps.setTimestamp(10, Timestamp.from(now));
          ps.executeUpdate();
        }
        CollectionCreatedEventPublisher.enqueueIfConfigured(
            conn, outboxStore, internalContextProvider, idGenerator,
            tenantId, id, sourceType, Long.toString(sourceId), customerId, amount, currency, now);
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
    return id;
  }

  public long allocateAndPostLedger(
      long tenantId, long collectionId, int collectionVersion,
      long receivableId, int receivableVersion,
      BigDecimal amount, String currency, long operatorId) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    Instant now = clock.instant();
    LocalDate postingDate = now.atOffset(ZoneOffset.UTC).toLocalDate();
    long allocationId = idGenerator.getAsLong();
    long entryId = idGenerator.getAsLong();

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        int colUpdated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE collection_record SET allocated_amount = allocated_amount + ?, "
                + "unallocated_amount = unallocated_amount - ?, "
                + "status = CASE WHEN unallocated_amount - ? = 0 THEN 'ALLOCATED' ELSE 'PARTIAL' END, "
                + "version = version + 1 "
                + "WHERE tenant_id = ? AND id = ? AND version = ? AND unallocated_amount >= ?")) {
          ps.setBigDecimal(1, amount);
          ps.setBigDecimal(2, amount);
          ps.setBigDecimal(3, amount);
          ps.setLong(4, tenantId);
          ps.setLong(5, collectionId);
          ps.setInt(6, collectionVersion);
          ps.setBigDecimal(7, amount);
          colUpdated = ps.executeUpdate();
        }
        if (colUpdated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        int recvUpdated;
        try (PreparedStatement ps = conn.prepareStatement(
            "UPDATE receivable SET allocated_amount = allocated_amount + ?, "
                + "outstanding_amount = outstanding_amount - ?, "
                + "status = CASE WHEN outstanding_amount - ? = 0 THEN 'PAID' ELSE 'PARTIAL' END, "
                + "version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND version = ? AND outstanding_amount >= ?")) {
          ps.setBigDecimal(1, amount);
          ps.setBigDecimal(2, amount);
          ps.setBigDecimal(3, amount);
          ps.setTimestamp(4, Timestamp.from(now));
          ps.setLong(5, tenantId);
          ps.setLong(6, receivableId);
          ps.setInt(7, receivableVersion);
          ps.setBigDecimal(8, amount);
          recvUpdated = ps.executeUpdate();
        }
        if (recvUpdated != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }

        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO payment_allocation (id, tenant_id, collection_id, receivable_id, allocation_amount, "
                + "allocation_type, operator_id, allocated_at, status) "
                + "VALUES (?, ?, ?, ?, ?, 'MANUAL', ?, ?, 'POSTED')")) {
          ps.setLong(1, allocationId);
          ps.setLong(2, tenantId);
          ps.setLong(3, collectionId);
          ps.setLong(4, receivableId);
          ps.setBigDecimal(5, amount);
          ps.setLong(6, operatorId);
          ps.setTimestamp(7, Timestamp.from(now));
          ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO accounting_entry (id, tenant_id, entry_no, business_type, business_id, posting_type, "
                + "occurred_at, posting_date, status, description) "
                + "VALUES (?, ?, ?, 'ALLOCATION', ?, 'POST', ?, ?, 'POSTED', 'Payment allocation')")) {
          ps.setLong(1, entryId);
          ps.setLong(2, tenantId);
          ps.setString(3, "JE-" + entryId);
          ps.setLong(4, allocationId);
          ps.setTimestamp(5, Timestamp.from(now));
          ps.setDate(6, Date.valueOf(postingDate));
          ps.executeUpdate();
        }

        insertLedgerLine(conn, tenantId, entryId, "1002_BANK", "DEBIT", amount, currency);
        insertLedgerLine(conn, tenantId, entryId, "1122_AR", "CREDIT", amount, currency);

        conn.commit();
        committed = true;
        return allocationId;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public BigDecimal findReceivableOutstanding(long tenantId, long receivableId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT outstanding_amount FROM receivable WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, receivableId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getBigDecimal("outstanding_amount") : null;
      }
    }
  }

  private void insertLedgerLine(
      Connection conn, long tenantId, long entryId, String accountCode,
      String direction, BigDecimal amount, String currency) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement(
        "INSERT INTO accounting_line (id, tenant_id, entry_id, account_code, direction, amount, currency) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
      ps.setLong(1, idGenerator.getAsLong());
      ps.setLong(2, tenantId);
      ps.setLong(3, entryId);
      ps.setString(4, accountCode);
      ps.setString(5, direction);
      ps.setBigDecimal(6, amount);
      ps.setString(7, currency);
      ps.executeUpdate();
    }
  }

  public List<ReceivableView> listReceivables(long tenantId, Long customerId, Long agreementId, String status)
      throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, receivable_no, customer_id, agreement_id, bill_id, charge_type, "
            + "due_date, receivable_amount, allocated_amount, outstanding_amount, status, version "
            + "FROM receivable WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (customerId != null) {
      sql.append(" AND customer_id = ?");
      params.add(customerId);
    }
    if (agreementId != null) {
      sql.append(" AND agreement_id = ?");
      params.add(agreementId);
    }
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      params.add(status.trim());
    }
    sql.append(" ORDER BY id DESC");
    List<ReceivableView> list = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new ReceivableView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("receivable_no"),
              rs.getLong("customer_id"), rs.getLong("agreement_id"), rs.getLong("bill_id"),
              rs.getString("charge_type"), rs.getDate("due_date").toLocalDate(),
              rs.getBigDecimal("receivable_amount"), rs.getBigDecimal("allocated_amount"),
              rs.getBigDecimal("outstanding_amount"), rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return list;
  }

  public long reverseAllocation(long tenantId, long allocationId, String reason, long operatorId) throws SQLException {
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    Instant now = clock.instant();
    LocalDate postingDate = now.atOffset(ZoneOffset.UTC).toLocalDate();
    long reversalId = idGenerator.getAsLong();
    long entryId = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        long collectionId;
        long receivableId;
        BigDecimal amt;
        String status;
        try (PreparedStatement sel = conn.prepareStatement(
            "SELECT collection_id, receivable_id, allocation_amount, status FROM payment_allocation "
                + "WHERE tenant_id = ? AND id = ?")) {
          sel.setLong(1, tenantId);
          sel.setLong(2, allocationId);
          try (ResultSet rs = sel.executeQuery()) {
            if (!rs.next()) {
              throw new BusinessException(FINANCE_NOT_FOUND);
            }
            collectionId = rs.getLong("collection_id");
            receivableId = rs.getLong("receivable_id");
            amt = rs.getBigDecimal("allocation_amount");
            status = rs.getString("status");
          }
        }
        if (!"POSTED".equals(status)) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        int allocUpd;
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE payment_allocation SET status = 'REVERSED' WHERE tenant_id = ? AND id = ? AND status = 'POSTED'")) {
          upd.setLong(1, tenantId);
          upd.setLong(2, allocationId);
          allocUpd = upd.executeUpdate();
        }
        if (allocUpd != 1) {
          conn.rollback();
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        try (PreparedStatement rev = conn.prepareStatement(
            "INSERT INTO allocation_reversal (id, tenant_id, original_allocation_id, reversal_amount, reason, operator_id, reversed_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          rev.setLong(1, reversalId);
          rev.setLong(2, tenantId);
          rev.setLong(3, allocationId);
          rev.setBigDecimal(4, amt);
          rev.setString(5, reason.trim());
          rev.setLong(6, operatorId);
          rev.setTimestamp(7, Timestamp.from(now));
          rev.executeUpdate();
        }

        String currency = "CNY";
        int colVer;
        try (PreparedStatement selCol = conn.prepareStatement(
            "SELECT currency, version FROM collection_record WHERE tenant_id = ? AND id = ?")) {
          selCol.setLong(1, tenantId);
          selCol.setLong(2, collectionId);
          try (ResultSet rs = selCol.executeQuery()) {
            if (!rs.next()) throw new BusinessException(FINANCE_NOT_FOUND);
            currency = rs.getString("currency");
            colVer = rs.getInt("version");
          }
        }
        try (PreparedStatement updCol = conn.prepareStatement(
            "UPDATE collection_record SET allocated_amount = allocated_amount - ?, "
                + "unallocated_amount = unallocated_amount + ?, "
                + "status = CASE WHEN allocated_amount - ? = 0 THEN 'OPEN' ELSE 'PARTIAL' END, "
                + "version = version + 1 WHERE tenant_id = ? AND id = ? AND version = ? AND allocated_amount >= ?")) {
          updCol.setBigDecimal(1, amt);
          updCol.setBigDecimal(2, amt);
          updCol.setBigDecimal(3, amt);
          updCol.setLong(4, tenantId);
          updCol.setLong(5, collectionId);
          updCol.setInt(6, colVer);
          updCol.setBigDecimal(7, amt);
          if (updCol.executeUpdate() != 1) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }

        int recvVer;
        try (PreparedStatement selRecv = conn.prepareStatement(
            "SELECT version FROM receivable WHERE tenant_id = ? AND id = ?")) {
          selRecv.setLong(1, tenantId);
          selRecv.setLong(2, receivableId);
          try (ResultSet rs = selRecv.executeQuery()) {
            if (!rs.next()) throw new BusinessException(FINANCE_NOT_FOUND);
            recvVer = rs.getInt("version");
          }
        }
        try (PreparedStatement updRecv = conn.prepareStatement(
            "UPDATE receivable SET allocated_amount = allocated_amount - ?, "
                + "outstanding_amount = outstanding_amount + ?, "
                + "status = CASE WHEN allocated_amount - ? = 0 THEN 'OPEN' ELSE 'PARTIAL' END, "
                + "version = version + 1, updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND version = ? AND allocated_amount >= ?")) {
          updRecv.setBigDecimal(1, amt);
          updRecv.setBigDecimal(2, amt);
          updRecv.setBigDecimal(3, amt);
          updRecv.setTimestamp(4, Timestamp.from(now));
          updRecv.setLong(5, tenantId);
          updRecv.setLong(6, receivableId);
          updRecv.setInt(7, recvVer);
          updRecv.setBigDecimal(8, amt);
          if (updRecv.executeUpdate() != 1) {
            conn.rollback();
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }

        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO accounting_entry (id, tenant_id, entry_no, business_type, business_id, posting_type, "
                + "occurred_at, posting_date, status, description) "
                + "VALUES (?, ?, ?, 'ALLOCATION', ?, 'REVERSE', ?, ?, 'POSTED', ?)")) {
          ps.setLong(1, entryId);
          ps.setLong(2, tenantId);
          ps.setString(3, "JER-" + entryId);
          ps.setLong(4, allocationId);
          ps.setTimestamp(5, Timestamp.from(now));
          ps.setDate(6, Date.valueOf(postingDate));
          ps.setString(7, "Allocation reversal: " + reason.trim());
          ps.executeUpdate();
        }
        insertLedgerLine(conn, tenantId, entryId, "1122_AR", "DEBIT", amt, currency);
        insertLedgerLine(conn, tenantId, entryId, "1002_BANK", "CREDIT", amt, currency);
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, operatorId, "ALLOCATION", allocationId, "ALLOCATION_REVERSED",
              "{\"status\":\"POSTED\"}",
              "{\"status\":\"REVERSED\",\"reversalId\":" + reversalId + ",\"amount\":\"" + amt.toPlainString() + "\"}",
              reason.trim(), null, now));
        }

        conn.commit();
        committed = true;
        return reversalId;
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public PaymentTargetQuoteView quotePaymentTargets(
      long tenantId, long customerId, List<PaymentTargetItemCmd> targets) throws SQLException {
    if (targets == null || targets.isEmpty()) {
      throw new IllegalArgumentException("targets must not be empty");
    }
    List<QuotedTargetView> quoted = new ArrayList<>();
    BigDecimal total = BigDecimal.ZERO;
    String currency = "CNY";
    try (Connection conn = dataSource.getConnection()) {
      for (PaymentTargetItemCmd target : targets) {
        String type = target.businessType().trim().toUpperCase();
        if ("RECEIVABLE".equals(type)) {
          try (PreparedStatement ps = conn.prepareStatement(
              "SELECT receivable_no, charge_type, outstanding_amount FROM receivable "
                  + "WHERE tenant_id = ? AND id = ? AND customer_id = ?")) {
            ps.setLong(1, tenantId);
            ps.setLong(2, target.businessId());
            ps.setLong(3, customerId);
            try (ResultSet rs = ps.executeQuery()) {
              if (!rs.next()) {
                throw new BusinessException(FINANCE_NOT_FOUND);
              }
              BigDecimal outstanding = rs.getBigDecimal("outstanding_amount");
              BigDecimal allowed = target.requestedAmount() != null
                  ? outstanding.min(target.requestedAmount()).max(BigDecimal.ZERO) : outstanding;
              quoted.add(new QuotedTargetView(type, target.businessId(), rs.getString("receivable_no"),
                  rs.getString("charge_type"), outstanding, allowed));
              total = total.add(allowed);
            }
          }
        } else if ("SECURITY_DEPOSIT".equals(type)) {
          try (PreparedStatement ps = conn.prepareStatement(
              "SELECT currency, required_amount, received_amount FROM security_deposit_account "
                  + "WHERE tenant_id = ? AND agreement_id = ? AND customer_id = ?")) {
            ps.setLong(1, tenantId);
            ps.setLong(2, target.businessId());
            ps.setLong(3, customerId);
            try (ResultSet rs = ps.executeQuery()) {
              if (!rs.next()) {
                throw new BusinessException(FINANCE_NOT_FOUND);
              }
              currency = rs.getString("currency");
              BigDecimal remaining = rs.getBigDecimal("required_amount").subtract(rs.getBigDecimal("received_amount"))
                  .max(BigDecimal.ZERO);
              BigDecimal allowed = target.requestedAmount() != null
                  ? remaining.min(target.requestedAmount()).max(BigDecimal.ZERO) : remaining;
              quoted.add(new QuotedTargetView(type, target.businessId(), "DEP-" + target.businessId(),
                  "SECURITY_DEPOSIT", remaining, allowed));
              total = total.add(allowed);
            }
          }
        } else {
          BigDecimal allowed = target.requestedAmount() != null ? target.requestedAmount().max(BigDecimal.ZERO) : BigDecimal.ZERO;
          quoted.add(new QuotedTargetView(type, target.businessId(), type + "-" + target.businessId(),
              type, allowed, allowed));
          total = total.add(allowed);
        }
      }
    }
    return new PaymentTargetQuoteView(customerId, currency, total, "qv-" + clock.instant().toEpochMilli(), quoted);
  }

  public RefundReservationView reserveRefundAmount(
      long tenantId, String refundRequestId, long paymentOrderId, long originalPaymentTransactionId,
      long customerId, BigDecimal requestedAmount, String currency, List<Long> allocationIds) throws SQLException {
    if (refundRequestId == null || refundRequestId.isBlank() || requestedAmount == null
        || requestedAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Invalid refund reservation request");
    }
    Instant now = clock.instant();
    String resolvedCurrency = (currency == null || currency.isBlank()) ? "CNY" : currency.trim().toUpperCase();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement existing = conn.prepareStatement(
          "SELECT id, reservation_no, reserved_amount, currency, status FROM refund_amount_reservation "
              + "WHERE tenant_id = ? AND refund_request_id = ?")) {
        existing.setLong(1, tenantId);
        existing.setString(2, refundRequestId.trim());
        try (ResultSet rs = existing.executeQuery()) {
          if (rs.next()) {
            long resId = rs.getLong("id");
            return new RefundReservationView(
                rs.getString("reservation_no"), rs.getBigDecimal("reserved_amount"),
                rs.getString("currency"), rs.getString("status"),
                loadRefundTargets(conn, tenantId, resId));
          }
        }
      }

      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        long resId = idGenerator.getAsLong();
        String resNo = "RR-" + resId;
        List<RefundReservationTargetView> targets = new ArrayList<>();
        if (allocationIds != null && !allocationIds.isEmpty()) {
          BigDecimal remainingToReserve = requestedAmount;
          for (Long allocId : allocationIds) {
            if (remainingToReserve.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal allocatedAmt = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement(
                "SELECT allocation_amount FROM payment_allocation WHERE tenant_id = ? AND id = ? AND status = 'POSTED'")) {
              ps.setLong(1, tenantId);
              ps.setLong(2, allocId);
              try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) allocatedAmt = rs.getBigDecimal("allocation_amount");
              }
            }
            BigDecimal alreadyReserved = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COALESCE(SUM(t.reserved_amount), 0) FROM refund_reservation_target t "
                    + "JOIN refund_amount_reservation r ON t.refund_reservation_id = r.id AND t.tenant_id = r.tenant_id "
                    + "WHERE t.tenant_id = ? AND t.target_type = 'ALLOCATION' AND t.target_id = ? "
                    + "AND r.status IN ('RESERVED', 'CONFIRMED')")) {
              ps.setLong(1, tenantId);
              ps.setLong(2, allocId);
              try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) alreadyReserved = rs.getBigDecimal(1);
              }
            }
            BigDecimal avail = allocatedAmt.subtract(alreadyReserved).max(BigDecimal.ZERO);
            BigDecimal take = avail.min(remainingToReserve);
            if (take.compareTo(BigDecimal.ZERO) > 0) {
              targets.add(new RefundReservationTargetView("ALLOCATION", allocId, take));
              remainingToReserve = remainingToReserve.subtract(take);
            }
          }
          if (remainingToReserve.compareTo(BigDecimal.ZERO) > 0) {
            conn.rollback();
            throw new BusinessException(INSUFFICIENT_REFUNDABLE_AMOUNT);
          }
        } else {
          targets.add(new RefundReservationTargetView("CUSTOMER_ADVANCE", paymentOrderId, requestedAmount));
        }

        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO refund_amount_reservation (id, tenant_id, reservation_no, refund_request_id, "
                + "payment_order_id, original_payment_transaction_id, customer_id, currency, requested_amount, "
                + "reserved_amount, confirmed_amount, status, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'RESERVED', 0, ?, ?)")) {
          ps.setLong(1, resId);
          ps.setLong(2, tenantId);
          ps.setString(3, resNo);
          ps.setString(4, refundRequestId.trim());
          ps.setLong(5, paymentOrderId);
          ps.setLong(6, originalPaymentTransactionId);
          ps.setLong(7, customerId);
          ps.setString(8, resolvedCurrency);
          ps.setBigDecimal(9, requestedAmount);
          ps.setBigDecimal(10, requestedAmount);
          ps.setTimestamp(11, Timestamp.from(now));
          ps.setTimestamp(12, Timestamp.from(now));
          ps.executeUpdate();
        }
        for (RefundReservationTargetView t : targets) {
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO refund_reservation_target (id, tenant_id, refund_reservation_id, target_type, "
                  + "target_id, reserved_amount, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, resId);
            ps.setString(4, t.targetType());
            ps.setLong(5, t.targetId());
            ps.setBigDecimal(6, t.reservedAmount());
            ps.setTimestamp(7, Timestamp.from(now));
            ps.executeUpdate();
          }
        }
        conn.commit();
        committed = true;
        return new RefundReservationView(resNo, requestedAmount, resolvedCurrency, "RESERVED", targets);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public RefundReservationView confirmRefundReservation(long tenantId, String reservationNo, BigDecimal amount)
      throws SQLException {
    return transitionRefundReservation(tenantId, reservationNo, "CONFIRMED", amount);
  }

  public RefundReservationView releaseRefundReservation(long tenantId, String reservationNo) throws SQLException {
    return transitionRefundReservation(tenantId, reservationNo, "RELEASED", null);
  }

  private RefundReservationView transitionRefundReservation(
      long tenantId, String reservationNo, String targetStatus, BigDecimal confirmedAmount) throws SQLException {
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      long id;
      BigDecimal reservedAmt;
      String currency;
      String status;
      int version;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, reserved_amount, currency, status, version FROM refund_amount_reservation "
              + "WHERE tenant_id = ? AND reservation_no = ?")) {
        sel.setLong(1, tenantId);
        sel.setString(2, reservationNo);
        try (ResultSet rs = sel.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          id = rs.getLong("id");
          reservedAmt = rs.getBigDecimal("reserved_amount");
          currency = rs.getString("currency");
          status = rs.getString("status");
          version = rs.getInt("version");
        }
      }
      if (targetStatus.equals(status)) {
        return new RefundReservationView(reservationNo, reservedAmt, currency, status, loadRefundTargets(conn, tenantId, id));
      }
      if (!"RESERVED".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      String sql = "CONFIRMED".equals(targetStatus)
          ? "UPDATE refund_amount_reservation SET status = 'CONFIRMED', confirmed_amount = ?, version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status = 'RESERVED' AND version = ?"
          : "UPDATE refund_amount_reservation SET status = 'RELEASED', version = version + 1, updated_at = ? "
              + "WHERE tenant_id = ? AND id = ? AND status = 'RESERVED' AND version = ?";
      try (PreparedStatement upd = conn.prepareStatement(sql)) {
        int idx = 1;
        if ("CONFIRMED".equals(targetStatus)) {
          upd.setBigDecimal(idx++, confirmedAmount != null ? confirmedAmount : reservedAmt);
        }
        upd.setTimestamp(idx++, Timestamp.from(now));
        upd.setLong(idx++, tenantId);
        upd.setLong(idx++, id);
        upd.setInt(idx, version);
        if (upd.executeUpdate() != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      return new RefundReservationView(reservationNo, reservedAmt, currency, targetStatus, loadRefundTargets(conn, tenantId, id));
    }
  }

  private static List<RefundReservationTargetView> loadRefundTargets(Connection conn, long tenantId, long resId)
      throws SQLException {
    List<RefundReservationTargetView> list = new ArrayList<>();
    try (PreparedStatement ps = conn.prepareStatement(
        "SELECT target_type, target_id, reserved_amount FROM refund_reservation_target "
            + "WHERE tenant_id = ? AND refund_reservation_id = ? ORDER BY id")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, resId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          list.add(new RefundReservationTargetView(
              rs.getString("target_type"), rs.getLong("target_id"), rs.getBigDecimal("reserved_amount")));
        }
      }
    }
    return list;
  }

  public InvoiceEligibilityView checkInvoiceEligibility(long tenantId, long allocationId) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      BigDecimal allocated = null;
      String status = null;
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT allocation_amount, status FROM payment_allocation WHERE tenant_id = ? AND id = ?")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, allocationId);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) {
            throw new BusinessException(FINANCE_NOT_FOUND);
          }
          allocated = rs.getBigDecimal("allocation_amount");
          status = rs.getString("status");
        }
      }
      BigDecimal reserved = BigDecimal.ZERO;
      try (PreparedStatement ps = conn.prepareStatement(
          "SELECT COALESCE(SUM(reserved_amount), 0) FROM invoice_quota_reservation "
              + "WHERE tenant_id = ? AND allocation_id = ? AND status IN ('RESERVED', 'COMMITTED')")) {
        ps.setLong(1, tenantId);
        ps.setLong(2, allocationId);
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next()) reserved = rs.getBigDecimal(1);
        }
      }
      BigDecimal avail = "POSTED".equals(status) ? allocated.subtract(reserved).max(BigDecimal.ZERO) : BigDecimal.ZERO;
      return new InvoiceEligibilityView(allocationId, avail.compareTo(BigDecimal.ZERO) > 0, allocated, reserved, avail);
    }
  }

  public InvoiceQuotaReservationView reserveInvoiceQuota(
      long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount) throws SQLException {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement existing = conn.prepareStatement(
          "SELECT id, allocation_id, invoice_application_id, reserved_amount, status "
              + "FROM invoice_quota_reservation WHERE tenant_id = ? AND invoice_application_id = ?")) {
        existing.setLong(1, tenantId);
        existing.setLong(2, invoiceApplicationId);
        try (ResultSet rs = existing.executeQuery()) {
          if (rs.next()) {
            return new InvoiceQuotaReservationView(
                rs.getLong("id"), rs.getLong("allocation_id"), rs.getLong("invoice_application_id"),
                rs.getBigDecimal("reserved_amount"), rs.getString("status"));
          }
        }
      }
      InvoiceEligibilityView elig = checkInvoiceEligibility(tenantId, allocationId);
      if (elig.availableAmount().compareTo(amount) < 0) {
        throw new BusinessException(INVOICE_QUOTA_EXCEEDED);
      }
      long id = idGenerator.getAsLong();
      try (PreparedStatement ins = conn.prepareStatement(
          "INSERT INTO invoice_quota_reservation (id, tenant_id, allocation_id, invoice_application_id, "
              + "reserved_amount, status, version, created_at, updated_at) "
              + "VALUES (?, ?, ?, ?, ?, 'RESERVED', 0, ?, ?)")) {
        ins.setLong(1, id);
        ins.setLong(2, tenantId);
        ins.setLong(3, allocationId);
        ins.setLong(4, invoiceApplicationId);
        ins.setBigDecimal(5, amount);
        ins.setTimestamp(6, Timestamp.from(now));
        ins.setTimestamp(7, Timestamp.from(now));
        ins.executeUpdate();
      }
      return new InvoiceQuotaReservationView(id, allocationId, invoiceApplicationId, amount, "RESERVED");
    }
  }

  public ReconciliationBatchView runReconciliationBatch(long tenantId, String channel, LocalDate statementDate)
      throws SQLException {
    if (channel == null || channel.isBlank() || statementDate == null) {
      throw new IllegalArgumentException("channel and statementDate are required");
    }
    String normalizedChannel = channel.trim().toUpperCase();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT id, batch_no, status, matched_count, exception_count FROM reconciliation_batch "
              + "WHERE tenant_id = ? AND channel = ? AND statement_date = ?")) {
        sel.setLong(1, tenantId);
        sel.setString(2, normalizedChannel);
        sel.setDate(3, Date.valueOf(statementDate));
        try (ResultSet rs = sel.executeQuery()) {
          if (rs.next()) {
            return new ReconciliationBatchView(
                rs.getLong("id"), rs.getString("batch_no"), normalizedChannel, statementDate,
                rs.getString("status"), rs.getLong("matched_count"), rs.getLong("exception_count"));
          }
        }
      }
      long batchId = idGenerator.getAsLong();
      String batchNo = "REC-" + normalizedChannel + "-" + statementDate + "-" + batchId;
      try (PreparedStatement ins = conn.prepareStatement(
          "INSERT INTO reconciliation_batch (id, tenant_id, batch_no, channel, statement_date, status, "
              + "total_channel_count, total_local_count, matched_count, exception_count, started_at, finished_at) "
              + "VALUES (?, ?, ?, ?, ?, 'COMPLETED', 0, 0, 0, 0, ?, ?)")) {
        ins.setLong(1, batchId);
        ins.setLong(2, tenantId);
        ins.setString(3, batchNo);
        ins.setString(4, normalizedChannel);
        ins.setDate(5, Date.valueOf(statementDate));
        ins.setTimestamp(6, Timestamp.from(now));
        ins.setTimestamp(7, Timestamp.from(now));
        ins.executeUpdate();
      }
      return new ReconciliationBatchView(batchId, batchNo, normalizedChannel, statementDate, "COMPLETED", 0L, 0L);
    }
  }

  /**
   * Lock-free optimistic-CAS batch transition marking past-due {@code OPEN}/{@code PARTIAL}
   * receivables with positive balance as {@code OVERDUE}.
   */
  public int markOverdueReceivables(int batchSize) throws SQLException {
    int limit = Math.max(1, Math.min(batchSize, 500));
    Instant now = clock.instant();
    LocalDate todayUtc = now.atOffset(ZoneOffset.UTC).toLocalDate();
    Timestamp nowTs = Timestamp.from(now);
    Date todaySql = Date.valueOf(todayUtc);
    record Candidate(long tenantId, long id, int version) {}
    List<Candidate> candidates = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT tenant_id, id, version FROM receivable "
                 + "WHERE status IN ('OPEN', 'PARTIAL') AND outstanding_amount > 0 AND due_date < ? "
                 + "ORDER BY due_date ASC, id ASC LIMIT ?")) {
      ps.setDate(1, todaySql);
      ps.setInt(2, limit);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          candidates.add(new Candidate(rs.getLong("tenant_id"), rs.getLong("id"), rs.getInt("version")));
        }
      }
    }
    int updated = 0;
    for (Candidate c : candidates) {
      try (Connection conn = dataSource.getConnection();
           PreparedStatement upd = conn.prepareStatement(
               "UPDATE receivable SET status = 'OVERDUE', version = version + 1, updated_at = ? "
                   + "WHERE tenant_id = ? AND id = ? AND status IN ('OPEN', 'PARTIAL') "
                   + "AND outstanding_amount > 0 AND due_date < ? AND version = ?")) {
        upd.setTimestamp(1, nowTs);
        upd.setLong(2, c.tenantId());
        upd.setLong(3, c.id());
        upd.setDate(4, todaySql);
        upd.setInt(5, c.version());
        if (upd.executeUpdate() == 1) {
          updated++;
        }
      }
    }
    return updated;
  }
}
