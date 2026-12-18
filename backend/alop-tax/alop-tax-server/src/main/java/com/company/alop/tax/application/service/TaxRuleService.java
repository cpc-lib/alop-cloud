package com.company.alop.tax.application.service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free Tax Rule service enforcing TAX-001 (effective-date tax rate snapshot lookup).
 */
public class TaxRuleService {

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public TaxRuleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public long publishRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, String taxMode,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo, int versionNo) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO tax_rule (id, tenant_id, jurisdiction_code, tax_category_code, tax_mode, tax_rate, "
                 + "effective_from, effective_to, version_no, status, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, jurisdictionCode);
      ps.setString(4, taxCategoryCode);
      ps.setString(5, taxMode);
      ps.setBigDecimal(6, taxRate);
      ps.setTimestamp(7, Timestamp.from(effectiveFrom));
      ps.setTimestamp(8, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.setInt(9, versionNo);
      ps.setTimestamp(10, Timestamp.from(now));
      ps.setTimestamp(11, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public Optional<BigDecimal> resolveEffectiveRate(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant asOf) throws SQLException {
    String sql = "SELECT tax_rate FROM tax_rule "
        + "WHERE tenant_id = ? AND jurisdiction_code = ? AND tax_category_code = ? AND status = 'ACTIVE' "
        + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
        + "ORDER BY version_no DESC LIMIT 1";
    Timestamp ts = Timestamp.from(asOf);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setString(2, jurisdictionCode);
      ps.setString(3, taxCategoryCode);
      ps.setTimestamp(4, ts);
      ps.setTimestamp(5, ts);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? Optional.of(rs.getBigDecimal("tax_rate")) : Optional.empty();
      }
    }
  }
}
