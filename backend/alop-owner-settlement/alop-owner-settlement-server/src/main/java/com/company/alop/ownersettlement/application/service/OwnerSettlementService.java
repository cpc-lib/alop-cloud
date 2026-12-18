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
import java.util.ArrayList;
import java.util.List;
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

  public record PropertyOwnerView(
      long id, long tenantId, String ownerNo, String ownerType, String ownerName,
      String taxNo, String status, int version) {}

  public record OwnerSettlementBatchView(
      long id, long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossEligibleAmount, BigDecimal deductionAmount, BigDecimal payableAmount,
      String currency, String status, int version) {}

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

  public List<PropertyOwnerView> listPropertyOwners(long tenantId) throws SQLException {
    List<PropertyOwnerView> items = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "SELECT id, tenant_id, owner_no, owner_type, owner_name, tax_no, status, version "
                 + "FROM property_owner WHERE tenant_id = ? ORDER BY id DESC")) {
      ps.setLong(1, tenantId);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          items.add(new PropertyOwnerView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("owner_no"),
              rs.getString("owner_type"), rs.getString("owner_name"), rs.getString("tax_no"),
              rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return items;
  }

  public PropertyOwnerView createPropertyOwner(
      long tenantId, String ownerNo, String ownerType, String ownerName, String taxNo) throws SQLException {
    if (ownerType == null || ownerType.isBlank() || ownerName == null || ownerName.isBlank()) {
      throw new IllegalArgumentException("ownerType and ownerName must not be blank");
    }
    long id = idGenerator.getAsLong();
    String resolvedNo = (ownerNo == null || ownerNo.isBlank()) ? "OWN-" + id : ownerNo.trim();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO property_owner (id, tenant_id, owner_no, owner_type, owner_name, tax_no, "
                 + "status, version, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, resolvedNo);
      ps.setString(4, ownerType.trim());
      ps.setString(5, ownerName.trim());
      ps.setString(6, taxNo);
      ps.setTimestamp(7, Timestamp.from(now));
      ps.setTimestamp(8, Timestamp.from(now));
      ps.executeUpdate();
    }
    return new PropertyOwnerView(id, tenantId, resolvedNo, ownerType.trim(), ownerName.trim(), taxNo, "ACTIVE", 0);
  }

  public List<OwnerSettlementBatchView> listSettlementBatches(long tenantId, Long ownerId, String status)
      throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, batch_no, owner_id, period_start, period_end, "
            + "gross_eligible_amount, deduction_amount, payable_amount, currency, status, version "
            + "FROM owner_settlement_batch WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (ownerId != null) {
      sql.append(" AND owner_id = ?");
      params.add(ownerId);
    }
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      params.add(status.trim());
    }
    sql.append(" ORDER BY id DESC");
    List<OwnerSettlementBatchView> items = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          items.add(new OwnerSettlementBatchView(
              rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("batch_no"),
              rs.getLong("owner_id"), rs.getDate("period_start").toLocalDate(),
              rs.getDate("period_end").toLocalDate(), rs.getBigDecimal("gross_eligible_amount"),
              rs.getBigDecimal("deduction_amount"), rs.getBigDecimal("payable_amount"),
              rs.getString("currency"), rs.getString("status"), rs.getInt("version")));
        }
      }
    }
    return items;
  }

  public OwnerSettlementBatchView createSettlementBatch(
      long tenantId, String batchNo, long ownerId, LocalDate periodStart, LocalDate periodEnd,
      BigDecimal grossAmount, BigDecimal deductionAmount, String currency) throws SQLException {
    if (periodStart == null || periodEnd == null || currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("periodStart, periodEnd, currency are required");
    }
    BigDecimal resolvedGross = grossAmount != null ? grossAmount : BigDecimal.ZERO;
    BigDecimal resolvedDeduction = deductionAmount != null ? deductionAmount : BigDecimal.ZERO;
    String resolvedCurrency = currency.trim().toUpperCase();
    String resolvedNo = (batchNo == null || batchNo.isBlank())
        ? "OSB-" + idGenerator.getAsLong() : batchNo.trim();
    long id = createBatch(tenantId, resolvedNo, ownerId, periodStart, periodEnd,
        resolvedGross, resolvedDeduction, resolvedCurrency);
    return new OwnerSettlementBatchView(
        id, tenantId, resolvedNo, ownerId, periodStart, periodEnd,
        resolvedGross, resolvedDeduction, resolvedGross.subtract(resolvedDeduction),
        resolvedCurrency, "DRAFT", 0);
  }
}
