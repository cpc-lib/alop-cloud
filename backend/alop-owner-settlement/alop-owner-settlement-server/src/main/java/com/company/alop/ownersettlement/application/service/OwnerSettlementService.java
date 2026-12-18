package com.company.alop.ownersettlement.application.service;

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
 * Lock-free, optimistic-CAS Owner Settlement service (OWN-001).
 */
public class OwnerSettlementService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public OwnerSettlementService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long createBatch(
      long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    BigDecimal payable = grossAmount.subtract(deductionAmount);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO owner_settlement_batch (id, tenant_id, batch_no, owner_id, period_start, period_end, "
                 + "gross_eligible_amount, deduction_amount, payable_amount, currency, status, version, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, batchNo);
      ps.setLong(4, ownerId);
      ps.setDate(5, Date.valueOf(periodStart));
      ps.setDate(6, Date.valueOf(periodEnd));
      ps.setBigDecimal(7, grossAmount);
      ps.setBigDecimal(8, deductionAmount);
      ps.setBigDecimal(9, payable);
      ps.setString(10, currency);
      ps.setTimestamp(11, Timestamp.from(now));
      ps.setTimestamp(12, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public void approveBatch(long tenantId, long batchId, int expectedVersion) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "UPDATE owner_settlement_batch SET status = 'APPROVED', version = version + 1, updated_at = ? "
                 + "WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ?")) {
      ps.setTimestamp(1, Timestamp.from(clock.instant()));
      ps.setLong(2, tenantId);
      ps.setLong(3, batchId);
      ps.setInt(4, expectedVersion);
      if (ps.executeUpdate() != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
    }
  }

  public String findBatchStatus(long tenantId, long batchId) throws SQLException {
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT status FROM owner_settlement_batch WHERE tenant_id = ? AND id = ?")) {
      ps.setLong(1, tenantId);
      ps.setLong(2, batchId);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getString("status") : null;
      }
    }
  }
}
