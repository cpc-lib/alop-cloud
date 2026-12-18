package com.company.alop.finance.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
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
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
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

  public FinanceAllocationService(DataSource dataSource) {
    this(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }

  public FinanceAllocationService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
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
}
