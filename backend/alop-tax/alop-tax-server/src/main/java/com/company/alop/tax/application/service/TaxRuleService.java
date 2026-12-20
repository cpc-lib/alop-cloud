package com.company.alop.tax.application.service;

import com.company.alop.framework.audit.AuditLogEntry;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
  private final JdbcAuditLogWriter auditLogWriter;

  public static final ErrorDefinition TAX_RULE_NOT_FOUND =
      new ErrorDefinition("TAX_RULE_NOT_FOUND", 404, false, "Tax rule not found");

  public record TaxRuleRecord(
      long id, long tenantId, String jurisdictionCode, String taxCategoryCode,
      String taxMode, BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo,
      int versionNo, String status) {
  }

  public record TaxCalculationResult(
      String jurisdictionCode, String taxCategoryCode, String taxMode, BigDecimal taxRate,
      String currency, BigDecimal netAmount, BigDecimal taxAmount, BigDecimal grossAmount) {
  }

  public TaxRuleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public TaxRuleService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
  }

  public long publishRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, String taxMode,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo, int versionNo) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection()) {
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement ps = conn.prepareStatement(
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
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "TAX_RULE", id, "PUBLISH",
              null,
              "{\"jurisdiction\":\"" + escJson(jurisdictionCode)
                  + "\",\"category\":\"" + escJson(taxCategoryCode)
                  + "\",\"taxRate\":\"" + taxRate.toPlainString()
                  + "\",\"versionNo\":" + versionNo + ",\"status\":\"ACTIVE\"}",
              "tax rule published", null, now));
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

  public List<TaxRuleRecord> listRules(long tenantId, String category, String status) throws SQLException {
    StringBuilder sql = new StringBuilder(
        "SELECT id, tenant_id, jurisdiction_code, tax_category_code, tax_mode, tax_rate, "
            + "effective_from, effective_to, version_no, status FROM tax_rule WHERE tenant_id = ?");
    List<Object> params = new ArrayList<>();
    params.add(tenantId);
    if (category != null && !category.isBlank()) {
      sql.append(" AND tax_category_code = ?");
      params.add(category.trim());
    }
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      params.add(status.trim());
    }
    sql.append(" ORDER BY id DESC");
    List<TaxRuleRecord> result = new ArrayList<>();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql.toString())) {
      for (int i = 0; i < params.size(); i++) {
        ps.setObject(i + 1, params.get(i));
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Timestamp effTo = rs.getTimestamp("effective_to");
          result.add(new TaxRuleRecord(
              rs.getLong("id"),
              rs.getLong("tenant_id"),
              rs.getString("jurisdiction_code"),
              rs.getString("tax_category_code"),
              rs.getString("tax_mode"),
              rs.getBigDecimal("tax_rate"),
              rs.getTimestamp("effective_from").toInstant(),
              effTo == null ? null : effTo.toInstant(),
              rs.getInt("version_no"),
              rs.getString("status")));
        }
      }
    }
    return result;
  }

  public TaxRuleRecord createDraftRule(
      long tenantId, String jurisdictionCode, String taxCategoryCode, String taxMode,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo) throws SQLException {
    if (jurisdictionCode == null || jurisdictionCode.isBlank()
        || taxCategoryCode == null || taxCategoryCode.isBlank()
        || taxMode == null || taxMode.isBlank() || taxRate == null) {
      throw new IllegalArgumentException("Missing required tax rule fields");
    }
    Instant effFrom = effectiveFrom != null ? effectiveFrom : clock.instant();
    Instant now = clock.instant();
    long id = idGenerator.getAsLong();
    try (Connection conn = dataSource.getConnection()) {
      int nextVersion = 1;
      try (PreparedStatement maxPs = conn.prepareStatement(
          "SELECT COALESCE(MAX(version_no), 0) + 1 FROM tax_rule "
              + "WHERE tenant_id = ? AND jurisdiction_code = ? AND tax_category_code = ?")) {
        maxPs.setLong(1, tenantId);
        maxPs.setString(2, jurisdictionCode.trim());
        maxPs.setString(3, taxCategoryCode.trim());
        try (ResultSet rs = maxPs.executeQuery()) {
          if (rs.next()) {
            nextVersion = rs.getInt(1);
          }
        }
      }
      try (PreparedStatement ps = conn.prepareStatement(
          "INSERT INTO tax_rule (id, tenant_id, jurisdiction_code, tax_category_code, tax_mode, tax_rate, "
              + "effective_from, effective_to, version_no, status, created_at, updated_at) "
              + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?)")) {
        ps.setLong(1, id);
        ps.setLong(2, tenantId);
        ps.setString(3, jurisdictionCode.trim());
        ps.setString(4, taxCategoryCode.trim());
        ps.setString(5, taxMode.trim());
        ps.setBigDecimal(6, taxRate);
        ps.setTimestamp(7, Timestamp.from(effFrom));
        ps.setTimestamp(8, effectiveTo == null ? null : Timestamp.from(effectiveTo));
        ps.setInt(9, nextVersion);
        ps.setTimestamp(10, Timestamp.from(now));
        ps.setTimestamp(11, Timestamp.from(now));
        ps.executeUpdate();
      }
      return new TaxRuleRecord(id, tenantId, jurisdictionCode.trim(), taxCategoryCode.trim(),
          taxMode.trim(), taxRate, effFrom, effectiveTo, nextVersion, "DRAFT");
    }
  }

  public TaxRuleRecord publishDraftRule(long tenantId, long ruleId, Integer expectedVersion) throws SQLException {
    try (Connection conn = dataSource.getConnection()) {
      Integer currentVersion = null;
      String currentStatus = null;
      try (PreparedStatement sel = conn.prepareStatement(
          "SELECT version_no, status FROM tax_rule WHERE tenant_id = ? AND id = ?")) {
        sel.setLong(1, tenantId);
        sel.setLong(2, ruleId);
        try (ResultSet rs = sel.executeQuery()) {
          if (rs.next()) {
            currentVersion = rs.getInt("version_no");
            currentStatus = rs.getString("status");
          }
        }
      }
      if (currentVersion == null) {
        throw new BusinessException(TAX_RULE_NOT_FOUND);
      }
      if (!"DRAFT".equals(currentStatus)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      int matchVersion = (expectedVersion != null && expectedVersion > 0) ? expectedVersion : currentVersion;
      Instant now = clock.instant();
      boolean prev = conn.getAutoCommit();
      conn.setAutoCommit(false);
      boolean committed = false;
      boolean rolledBack = false;
      try {
        try (PreparedStatement upd = conn.prepareStatement(
            "UPDATE tax_rule SET status = 'ACTIVE', updated_at = ? "
                + "WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version_no = ?")) {
          upd.setTimestamp(1, Timestamp.from(now));
          upd.setLong(2, tenantId);
          upd.setLong(3, ruleId);
          upd.setInt(4, matchVersion);
          if (upd.executeUpdate() != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
          }
        }
        if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, null, "TAX_RULE", ruleId, "PUBLISH_DRAFT",
              "{\"status\":\"DRAFT\",\"versionNo\":" + matchVersion + "}",
              "{\"status\":\"ACTIVE\",\"versionNo\":" + matchVersion + "}",
              "draft tax rule published", null, now));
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
      return listRules(tenantId, null, null).stream()
          .filter(r -> r.id() == ruleId)
          .findFirst()
          .orElseThrow(() -> new BusinessException(TAX_RULE_NOT_FOUND));
    }
  }

  private static String escJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  public TaxCalculationResult calculateTax(
      long tenantId, String jurisdictionCode, String taxCategoryCode, Instant businessTime,
      BigDecimal amount, String currency, String amountMode) throws SQLException {
    if (taxCategoryCode == null || taxCategoryCode.isBlank() || amount == null || currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("Missing required tax calculation parameters");
    }
    String jurisdiction = (jurisdictionCode == null || jurisdictionCode.isBlank()) ? "CN" : jurisdictionCode.trim();
    Instant asOf = businessTime != null ? businessTime : clock.instant();
    String mode = "NON_TAXABLE";
    BigDecimal rate = BigDecimal.ZERO;

    String sql = "SELECT tax_mode, tax_rate FROM tax_rule "
        + "WHERE tenant_id IN (?, 0) AND jurisdiction_code = ? AND tax_category_code = ? AND status = 'ACTIVE' "
        + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
        + "ORDER BY tenant_id DESC, version_no DESC LIMIT 1";
    Timestamp ts = Timestamp.from(asOf);
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setString(2, jurisdiction);
      ps.setString(3, taxCategoryCode.trim());
      ps.setTimestamp(4, ts);
      ps.setTimestamp(5, ts);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          mode = rs.getString("tax_mode");
          rate = rs.getBigDecimal("tax_rate");
        }
      }
    }

    BigDecimal normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP);
    BigDecimal netAmount;
    BigDecimal taxAmount;
    BigDecimal grossAmount;
    boolean inclusiveInput = "GROSS".equalsIgnoreCase(amountMode) || "TAX_INCLUSIVE".equalsIgnoreCase(mode);
    if ("NON_TAXABLE".equalsIgnoreCase(mode) || rate.compareTo(BigDecimal.ZERO) == 0) {
      netAmount = normalizedAmount;
      taxAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      grossAmount = normalizedAmount;
    } else if (inclusiveInput) {
      grossAmount = normalizedAmount;
      netAmount = grossAmount.divide(BigDecimal.ONE.add(rate), 2, RoundingMode.HALF_UP);
      taxAmount = grossAmount.subtract(netAmount);
    } else {
      netAmount = normalizedAmount;
      taxAmount = netAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
      grossAmount = netAmount.add(taxAmount);
    }
    return new TaxCalculationResult(
        jurisdiction, taxCategoryCode.trim(), mode, rate, currency.trim().toUpperCase(),
        netAmount, taxAmount, grossAmount);
  }
}
