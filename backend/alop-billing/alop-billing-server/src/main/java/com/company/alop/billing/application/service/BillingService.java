package com.company.alop.billing.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free, optimistic-CAS Billing service (BIL-001: bill + traceable bill_item generation & issuance).
 */
public class BillingService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public BillingService(DataSource dataSource) {
    this(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }

  public BillingService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record BillItemCmd(
      String chargeType, String description, BigDecimal quantity, BigDecimal unitPrice,
      BigDecimal discountAmount, long sourceRuleId, String calculationTraceJson) {}

  public record BillRecord(
      long id, long tenantId, String billNo, long agreementId, long customerId,
      BigDecimal payableAmount, LocalDate dueDate, String status, int version) {}

  public BillRecord createDraftBill(
      long tenantId, String billNo, long agreementId, long customerId,
      Instant periodStart, Instant periodEnd, LocalDate dueDate, List<BillItemCmd> items) throws SQLException {
    if (items == null || items.isEmpty()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    long billId = idGenerator.getAsLong();
    BigDecimal totalOriginal = BigDecimal.ZERO;
    BigDecimal totalPayable = BigDecimal.ZERO;
    for (BillItemCmd item : items) {
      BigDecimal orig = item.quantity().multiply(item.unitPrice()).setScale(2, RoundingMode.HALF_UP);
      BigDecimal disc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
      totalOriginal = totalOriginal.add(orig);
      totalPayable = totalPayable.add(orig.subtract(disc));
    }

    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO bill (id, tenant_id, bill_no, agreement_id, customer_id, period_start, period_end, "
                + "original_amount, adjustment_amount, payable_amount, due_date, status, version) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 'DRAFT', 0)")) {
          ps.setLong(1, billId);
          ps.setLong(2, tenantId);
          ps.setString(3, billNo.trim());
          ps.setLong(4, agreementId);
          ps.setLong(5, customerId);
          ps.setTimestamp(6, Timestamp.from(periodStart));
          ps.setTimestamp(7, Timestamp.from(periodEnd));
          ps.setBigDecimal(8, totalOriginal);
          ps.setBigDecimal(9, totalPayable);
          ps.setDate(10, Date.valueOf(dueDate));
          ps.executeUpdate();
        }
        for (BillItemCmd item : items) {
          BigDecimal orig = item.quantity().multiply(item.unitPrice()).setScale(2, RoundingMode.HALF_UP);
          BigDecimal disc = item.discountAmount() != null ? item.discountAmount() : BigDecimal.ZERO;
          BigDecimal fin = orig.subtract(disc);
          try (PreparedStatement ps = conn.prepareStatement(
              "INSERT INTO bill_item (id, tenant_id, bill_id, charge_type, description, quantity, unit_price, "
                  + "original_amount, discount_amount, final_amount, source_rule_id, calculation_trace) "
                  + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, idGenerator.getAsLong());
            ps.setLong(2, tenantId);
            ps.setLong(3, billId);
            ps.setString(4, item.chargeType());
            ps.setString(5, item.description());
            ps.setBigDecimal(6, item.quantity());
            ps.setBigDecimal(7, item.unitPrice());
            ps.setBigDecimal(8, orig);
            ps.setBigDecimal(9, disc);
            ps.setBigDecimal(10, fin);
            ps.setLong(11, item.sourceRuleId());
            ps.setString(12, item.calculationTraceJson() != null ? item.calculationTraceJson() : "{}");
            ps.executeUpdate();
          }
        }
        conn.commit();
        committed = true;
        return new BillRecord(billId, tenantId, billNo.trim(), agreementId, customerId, totalPayable, dueDate, "DRAFT", 0);
      } catch (SQLException | RuntimeException | Error ex) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        throw ex;
      } finally {
        if (committed) conn.setAutoCommit(prev);
      }
    }
  }

  public void issueBill(long tenantId, long billId, int expectedVersion) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE bill SET status = 'ISSUED', issued_at = ?, version = version + 1 "
                 + "WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ?")) {
      ps.setTimestamp(1, Timestamp.from(clock.instant()));
      ps.setLong(2, tenantId);
      ps.setLong(3, billId);
      ps.setInt(4, expectedVersion);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public Optional<BillRecord> findBill(long tenantId, long billId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, bill_no, agreement_id, customer_id, payable_amount, due_date, status, version "
                 + "FROM bill WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, billId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(new BillRecord(
            rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("bill_no"),
            rs.getLong("agreement_id"), rs.getLong("customer_id"), rs.getBigDecimal("payable_amount"),
            rs.getDate("due_date").toLocalDate(), rs.getString("status"), rs.getInt("version")))
            : Optional.empty();
      }
    }
  }
}
