package com.company.alop.ap.application.service;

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

  public ApPayableService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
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
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE payable SET paid_amount = paid_amount + ?, outstanding_amount = outstanding_amount - ?, "
                 + "status = CASE WHEN outstanding_amount - ? = 0 THEN 'PAID' ELSE 'PARTIAL' END, "
                 + "version = version + 1, updated_at = ? "
                 + "WHERE tenant_id = ? AND id = ? AND version = ? AND outstanding_amount >= ?")) {
      ps.setBigDecimal(1, payoutAmount);
      ps.setBigDecimal(2, payoutAmount);
      ps.setBigDecimal(3, payoutAmount);
      ps.setTimestamp(4, Timestamp.from(clock.instant()));
      ps.setLong(5, tenantId);
      ps.setLong(6, payableId);
      ps.setInt(7, expectedVersion);
      ps.setBigDecimal(8, payoutAmount);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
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
}
