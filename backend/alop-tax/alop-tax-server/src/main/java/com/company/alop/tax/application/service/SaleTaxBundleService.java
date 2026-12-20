package com.company.alop.tax.application.service;

import com.company.alop.framework.common.error.BusinessException;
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
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Lock-free differentiated tax strategy engine for {@code SALE_FIRST_HAND} vs {@code LEASE}.
 * Contains zero hardcoded statutory tax rates and fails closed ({@code 409 TAX_RULE_NOT_FOUND})
 * whenever a required tax rule or deed-tax bracket is absent.
 */
public class SaleTaxBundleService {

  public static final ErrorDefinition TAX_RULE_MISSING =
      new ErrorDefinition("TAX_RULE_NOT_FOUND", 409, false, "缺少生效的售卖税率或阶梯规则");

  private final DataSource dataSource;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public SaleTaxBundleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record SaleTaxBundleRequest(
      String jurisdictionCode,
      String businessType,
      String vatMode,
      String propertyType,
      String buyerHomeOrdinal,
      BigDecimal area,
      BigDecimal grossAmount,
      BigDecimal landCostDeduction,
      String currency,
      Instant businessTime,
      boolean requireLatPrepay) {}

  public record RuleMatch(String mode, BigDecimal rate, int versionNo) {}

  public record SaleTaxBundleResult(
      String jurisdictionCode,
      String businessType,
      String vatMode,
      BigDecimal grossAmount,
      BigDecimal landCostDeduction,
      BigDecimal vatTaxableBase,
      BigDecimal vatRate,
      BigDecimal vatAmount,
      String deedTaxStatus,
      BigDecimal deedTaxRate,
      BigDecimal deedTaxAmount,
      BigDecimal stampDutyRate,
      BigDecimal stampDutyAmount,
      String latPrepayStatus,
      BigDecimal latPrepayRate,
      BigDecimal latPrepayEstimate,
      String currency,
      String ruleVersionSummaryJson) {}

  public long publishTierBracket(
      long tenantId, String jurisdictionCode, String taxType, String propertyType,
      String buyerHomeOrdinal, BigDecimal areaMinExclusive, BigDecimal areaMaxInclusive,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo, int versionNo) throws SQLException {
    long id = idGenerator.getAsLong();
    Instant now = clock.instant();
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(
             "INSERT INTO tax_tier_bracket (id, tenant_id, jurisdiction_code, tax_type, property_type, "
                 + "buyer_home_ordinal, area_min_exclusive, area_max_inclusive, tax_rate, "
                 + "effective_from, effective_to, version_no, status, created_at, updated_at) "
                 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
      ps.setLong(1, id);
      ps.setLong(2, tenantId);
      ps.setString(3, jurisdictionCode.trim());
      ps.setString(4, taxType.trim().toUpperCase());
      ps.setString(5, propertyType.trim().toUpperCase());
      ps.setString(6, buyerHomeOrdinal.trim().toUpperCase());
      ps.setBigDecimal(7, areaMinExclusive == null ? BigDecimal.ZERO : areaMinExclusive);
      ps.setBigDecimal(8, areaMaxInclusive);
      ps.setBigDecimal(9, taxRate);
      ps.setTimestamp(10, Timestamp.from(effectiveFrom));
      ps.setTimestamp(11, effectiveTo == null ? null : Timestamp.from(effectiveTo));
      ps.setInt(12, versionNo);
      ps.setTimestamp(13, Timestamp.from(now));
      ps.setTimestamp(14, Timestamp.from(now));
      ps.executeUpdate();
    }
    return id;
  }

  public SaleTaxBundleResult calculateSaleBundle(long tenantId, SaleTaxBundleRequest req) throws SQLException {
    if (req == null || req.grossAmount() == null || req.grossAmount().compareTo(BigDecimal.ZERO) <= 0
        || req.currency() == null || req.currency().isBlank()) {
      throw new IllegalArgumentException("grossAmount (>0) and currency are required");
    }
    String jurisdiction = (req.jurisdictionCode() == null || req.jurisdictionCode().isBlank())
        ? "CN" : req.jurisdictionCode().trim();
    String bizType = (req.businessType() == null || req.businessType().isBlank())
        ? "SALE_FIRST_HAND" : req.businessType().trim().toUpperCase();
    String vatMode = (req.vatMode() == null || req.vatMode().isBlank())
        ? "GENERAL_DEDUCTIBLE" : req.vatMode().trim().toUpperCase();
    String propType = (req.propertyType() == null || req.propertyType().isBlank())
        ? "RESIDENTIAL" : req.propertyType().trim().toUpperCase();
    String homeOrdinal = (req.buyerHomeOrdinal() == null || req.buyerHomeOrdinal().isBlank())
        ? "FIRST_HOME" : req.buyerHomeOrdinal().trim().toUpperCase();
    BigDecimal area = req.area() == null ? BigDecimal.ZERO : req.area();
    BigDecimal gross = req.grossAmount().setScale(2, RoundingMode.HALF_UP);
    BigDecimal landCost = req.landCostDeduction() == null
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : req.landCostDeduction().setScale(2, RoundingMode.HALF_UP);
    if (landCost.compareTo(BigDecimal.ZERO) < 0 || landCost.compareTo(gross) > 0) {
      throw new IllegalArgumentException("landCostDeduction must be between 0 and grossAmount");
    }
    Instant asOf = req.businessTime() == null ? clock.instant() : req.businessTime();
    String currency = req.currency().trim().toUpperCase();

    try (Connection conn = dataSource.getConnection()) {
      if ("LEASE".equals(bizType)) {
        RuleMatch leaseVat = findTaxRuleOrThrow(conn, tenantId, jurisdiction, "VAT_LEASE", asOf);
        RuleMatch leaseStamp = findTaxRuleOrThrow(conn, tenantId, jurisdiction, "STAMP_DUTY_LEASE", asOf);
        BigDecimal net = gross.divide(BigDecimal.ONE.add(leaseVat.rate()), 2, RoundingMode.HALF_UP);
        BigDecimal vatAmt = gross.subtract(net);
        BigDecimal stampAmt = net.multiply(leaseStamp.rate()).setScale(2, RoundingMode.HALF_UP);
        String summary = "{\"vatRuleV\":" + leaseVat.versionNo() + ",\"stampRuleV\":" + leaseStamp.versionNo() + "}";
        return new SaleTaxBundleResult(
            jurisdiction, bizType, leaseVat.mode(), gross, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
            net, leaseVat.rate(), vatAmt,
            "NOT_APPLICABLE", BigDecimal.ZERO, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
            leaseStamp.rate(), stampAmt,
            "NOT_APPLICABLE", BigDecimal.ZERO, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
            currency, summary);
      }

      if (!"SALE_FIRST_HAND".equals(bizType)) {
        throw new IllegalArgumentException("Unsupported businessType: " + bizType);
      }
      if (area.compareTo(BigDecimal.ZERO) <= 0) {
        throw new IllegalArgumentException("area (>0) is required for SALE_FIRST_HAND");
      }

      String vatCategory = switch (vatMode) {
        case "GENERAL_DEDUCTIBLE" -> "VAT_SALE_GENERAL";
        case "SIMPLE" -> "VAT_SALE_SIMPLE";
        case "PREPAY" -> "VAT_SALE_PREPAY";
        default -> throw new IllegalArgumentException("Unsupported vatMode: " + vatMode);
      };
      RuleMatch vatRule = findTaxRuleOrThrow(conn, tenantId, jurisdiction, vatCategory, asOf);
      BigDecimal appliedDeduction = "GENERAL_DEDUCTIBLE".equals(vatMode)
          ? landCost
          : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      BigDecimal vatTaxableBase;
      BigDecimal vatAmount;
      if ("PREPAY".equals(vatMode)) {
        vatTaxableBase = gross.divide(BigDecimal.ONE.add(vatRule.rate()), 2, RoundingMode.HALF_UP);
        vatAmount = vatTaxableBase.multiply(vatRule.rate()).setScale(2, RoundingMode.HALF_UP);
      } else {
        BigDecimal grossAfterDeduction = gross.subtract(appliedDeduction);
        vatTaxableBase = grossAfterDeduction.divide(BigDecimal.ONE.add(vatRule.rate()), 2, RoundingMode.HALF_UP);
        vatAmount = grossAfterDeduction.subtract(vatTaxableBase);
      }

      BigDecimal deedBase = gross.divide(BigDecimal.ONE.add(vatRule.rate()), 2, RoundingMode.HALF_UP);
      RuleMatch deedBracket = findTierBracketOrThrow(
          conn, tenantId, jurisdiction, "DEED_TAX", propType, homeOrdinal, area, asOf);
      BigDecimal deedTaxAmt = deedBase.multiply(deedBracket.rate()).setScale(2, RoundingMode.HALF_UP);

      String stampCategory = "RESIDENTIAL".equals(propType)
          ? "STAMP_DUTY_SALE_RESIDENTIAL" : "STAMP_DUTY_SALE_NON_RESIDENTIAL";
      RuleMatch stampRule = findTaxRuleOrThrow(conn, tenantId, jurisdiction, stampCategory, asOf);
      BigDecimal stampAmt = "NON_TAXABLE".equalsIgnoreCase(stampRule.mode())
          ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
          : deedBase.multiply(stampRule.rate()).setScale(2, RoundingMode.HALF_UP);

      RuleMatch latBracket = findTierBracketOptional(
          conn, tenantId, jurisdiction, "LAT_PREPAY", propType, "ANY", area, asOf);
      String latStatus;
      BigDecimal latRate;
      BigDecimal latEstimate;
      int latVersion = 0;
      if (latBracket == null) {
        if (req.requireLatPrepay()) {
          throw new BusinessException(TAX_RULE_MISSING);
        }
        latStatus = "NOT_CONFIGURED";
        latRate = BigDecimal.ZERO;
        latEstimate = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      } else {
        latStatus = "ESTIMATE_ONLY";
        latRate = latBracket.rate();
        latEstimate = deedBase.multiply(latRate).setScale(2, RoundingMode.HALF_UP);
        latVersion = latBracket.versionNo();
      }

      String summary = "{\"vatRuleV\":" + vatRule.versionNo()
          + ",\"deedBracketV\":" + deedBracket.versionNo()
          + ",\"stampRuleV\":" + stampRule.versionNo()
          + ",\"latBracketV\":" + latVersion + "}";
      return new SaleTaxBundleResult(
          jurisdiction, bizType, vatMode, gross, appliedDeduction,
          vatTaxableBase, vatRule.rate(), vatAmount,
          "CALCULATED", deedBracket.rate(), deedTaxAmt,
          stampRule.rate(), stampAmt,
          latStatus, latRate, latEstimate,
          currency, summary);
    }
  }

  private static RuleMatch findTaxRuleOrThrow(
      Connection conn, long tenantId, String jurisdiction, String category, Instant asOf) throws SQLException {
    String sql = "SELECT tax_mode, tax_rate, version_no FROM tax_rule "
        + "WHERE tenant_id IN (?, 0) AND jurisdiction_code = ? AND tax_category_code = ? AND status = 'ACTIVE' "
        + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
        + "ORDER BY tenant_id DESC, version_no DESC LIMIT 1";
    Timestamp ts = Timestamp.from(asOf);
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setString(2, jurisdiction);
      ps.setString(3, category);
      ps.setTimestamp(4, ts);
      ps.setTimestamp(5, ts);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          throw new BusinessException(TAX_RULE_MISSING);
        }
        return new RuleMatch(rs.getString("tax_mode"), rs.getBigDecimal("tax_rate"), rs.getInt("version_no"));
      }
    }
  }

  private static RuleMatch findTierBracketOrThrow(
      Connection conn, long tenantId, String jurisdiction, String taxType,
      String propertyType, String homeOrdinal, BigDecimal area, Instant asOf) throws SQLException {
    RuleMatch match = findTierBracketOptional(conn, tenantId, jurisdiction, taxType, propertyType, homeOrdinal, area, asOf);
    if (match == null) {
      throw new BusinessException(TAX_RULE_MISSING);
    }
    return match;
  }

  private static RuleMatch findTierBracketOptional(
      Connection conn, long tenantId, String jurisdiction, String taxType,
      String propertyType, String homeOrdinal, BigDecimal area, Instant asOf) throws SQLException {
    String sql = "SELECT tax_rate, version_no FROM tax_tier_bracket "
        + "WHERE tenant_id IN (?, 0) AND jurisdiction_code = ? AND tax_type = ? "
        + "AND property_type = ? AND buyer_home_ordinal IN (?, 'ANY') AND status = 'ACTIVE' "
        + "AND area_min_exclusive < ? AND (area_max_inclusive IS NULL OR area_max_inclusive >= ?) "
        + "AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) "
        + "ORDER BY tenant_id DESC, CASE WHEN buyer_home_ordinal = ? THEN 1 ELSE 0 END DESC, version_no DESC LIMIT 1";
    Timestamp ts = Timestamp.from(asOf);
    try (PreparedStatement ps = conn.prepareStatement(sql)) {
      ps.setLong(1, tenantId);
      ps.setString(2, jurisdiction);
      ps.setString(3, taxType);
      ps.setString(4, propertyType);
      ps.setString(5, homeOrdinal);
      ps.setBigDecimal(6, area);
      ps.setBigDecimal(7, area);
      ps.setTimestamp(8, ts);
      ps.setTimestamp(9, ts);
      ps.setString(10, homeOrdinal);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) {
          return null;
        }
        return new RuleMatch(taxType, rs.getBigDecimal("tax_rate"), rs.getInt("version_no"));
      }
    }
  }
}
