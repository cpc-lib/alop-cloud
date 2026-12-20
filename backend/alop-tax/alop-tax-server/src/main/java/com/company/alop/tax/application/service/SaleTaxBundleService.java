package com.company.alop.tax.application.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.tax.infrastructure.persistence.mapper.TaxMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free MyBatis-Plus + XML differentiated tax strategy engine for
 * {@code SALE_FIRST_HAND} vs {@code LEASE}. Fails closed ({@code 409 TAX_RULE_NOT_FOUND})
 * whenever a required tax rule or deed-tax bracket is absent.
 */
public class SaleTaxBundleService {

  public static final ErrorDefinition TAX_RULE_MISSING =
      new ErrorDefinition("TAX_RULE_NOT_FOUND", 409, false, "缺少生效的售卖税率或阶梯规则");

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;

  public SaleTaxBundleService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(TaxMapper.class),
        List.of("mapper/TaxMapper.xml")), idGenerator, clock);
  }

  public SaleTaxBundleService(SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record SaleTaxBundleRequest(
      String jurisdictionCode, String businessType, String vatMode, String propertyType,
      String buyerHomeOrdinal, BigDecimal area, BigDecimal grossAmount, BigDecimal landCostDeduction,
      String currency, Instant businessTime, boolean requireLatPrepay) {}

  public record RuleMatch(String mode, BigDecimal rate, int versionNo) {}

  public record SaleTaxBundleResult(
      String jurisdictionCode, String businessType, String vatMode, BigDecimal grossAmount,
      BigDecimal landCostDeduction, BigDecimal vatTaxableBase, BigDecimal vatRate, BigDecimal vatAmount,
      String deedTaxStatus, BigDecimal deedTaxRate, BigDecimal deedTaxAmount,
      BigDecimal stampDutyRate, BigDecimal stampDutyAmount,
      String latPrepayStatus, BigDecimal latPrepayRate, BigDecimal latPrepayEstimate,
      String currency, String ruleVersionSummaryJson) {}

  public long publishTierBracket(
      long tenantId, String jurisdictionCode, String taxType, String propertyType,
      String buyerHomeOrdinal, BigDecimal areaMinExclusive, BigDecimal areaMaxInclusive,
      BigDecimal taxRate, Instant effectiveFrom, Instant effectiveTo, int versionNo) throws SQLException {
    long id = idGenerator.getAsLong();
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      session.getMapper(TaxMapper.class).insertTierBracket(
          id, tenantId, jurisdictionCode.trim(), taxType.trim().toUpperCase(Locale.ROOT),
          propertyType.trim().toUpperCase(Locale.ROOT), buyerHomeOrdinal.trim().toUpperCase(Locale.ROOT),
          areaMinExclusive == null ? BigDecimal.ZERO : areaMinExclusive, areaMaxInclusive, taxRate,
          toUtc(effectiveFrom), toUtc(effectiveTo), versionNo, now);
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
        ? "SALE_FIRST_HAND" : req.businessType().trim().toUpperCase(Locale.ROOT);
    String vatMode = (req.vatMode() == null || req.vatMode().isBlank())
        ? "GENERAL_DEDUCTIBLE" : req.vatMode().trim().toUpperCase(Locale.ROOT);
    String propType = (req.propertyType() == null || req.propertyType().isBlank())
        ? "RESIDENTIAL" : req.propertyType().trim().toUpperCase(Locale.ROOT);
    String homeOrdinal = (req.buyerHomeOrdinal() == null || req.buyerHomeOrdinal().isBlank())
        ? "FIRST_HOME" : req.buyerHomeOrdinal().trim().toUpperCase(Locale.ROOT);
    BigDecimal area = req.area() == null ? BigDecimal.ZERO : req.area();
    BigDecimal gross = req.grossAmount().setScale(2, RoundingMode.HALF_UP);
    BigDecimal landCost = req.landCostDeduction() == null
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : req.landCostDeduction().setScale(2, RoundingMode.HALF_UP);
    if (landCost.compareTo(BigDecimal.ZERO) < 0 || landCost.compareTo(gross) > 0) {
      throw new IllegalArgumentException("landCostDeduction must be between 0 and grossAmount");
    }
    LocalDateTime asOf = toUtc(req.businessTime() == null ? clock.instant() : req.businessTime());
    String currency = req.currency().trim().toUpperCase(Locale.ROOT);

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      TaxMapper mapper = session.getMapper(TaxMapper.class);
      if ("LEASE".equals(bizType)) {
        RuleMatch leaseVat = findTaxRuleOrThrow(mapper, tenantId, jurisdiction, "VAT_LEASE", asOf);
        RuleMatch leaseStamp = findTaxRuleOrThrow(mapper, tenantId, jurisdiction, "STAMP_DUTY_LEASE", asOf);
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
      RuleMatch vatRule = findTaxRuleOrThrow(mapper, tenantId, jurisdiction, vatCategory, asOf);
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
          mapper, tenantId, jurisdiction, "DEED_TAX", propType, homeOrdinal, area, asOf);
      BigDecimal deedTaxAmt = deedBase.multiply(deedBracket.rate()).setScale(2, RoundingMode.HALF_UP);

      String stampCategory = "RESIDENTIAL".equals(propType)
          ? "STAMP_DUTY_SALE_RESIDENTIAL" : "STAMP_DUTY_SALE_NON_RESIDENTIAL";
      RuleMatch stampRule = findTaxRuleOrThrow(mapper, tenantId, jurisdiction, stampCategory, asOf);
      BigDecimal stampAmt = "NON_TAXABLE".equalsIgnoreCase(stampRule.mode())
          ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
          : deedBase.multiply(stampRule.rate()).setScale(2, RoundingMode.HALF_UP);

      RuleMatch latBracket = findTierBracketOptional(
          mapper, tenantId, jurisdiction, "LAT_PREPAY", propType, "ANY", area, asOf);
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
      TaxMapper mapper, long tenantId, String jurisdiction, String category, LocalDateTime asOf) {
    Map<String, Object> r = mapper.findActiveTaxRuleWithFallback(tenantId, jurisdiction, category, asOf);
    if (r == null) {
      throw new BusinessException(TAX_RULE_MISSING);
    }
    return new RuleMatch(
        (String) col(r, "tax_mode"),
        toBigDecimal(col(r, "tax_rate")),
        ((Number) col(r, "version_no")).intValue());
  }

  private static RuleMatch findTierBracketOrThrow(
      TaxMapper mapper, long tenantId, String jurisdiction, String taxType,
      String propertyType, String homeOrdinal, BigDecimal area, LocalDateTime asOf) {
    RuleMatch match = findTierBracketOptional(mapper, tenantId, jurisdiction, taxType, propertyType, homeOrdinal, area, asOf);
    if (match == null) {
      throw new BusinessException(TAX_RULE_MISSING);
    }
    return match;
  }

  private static RuleMatch findTierBracketOptional(
      TaxMapper mapper, long tenantId, String jurisdiction, String taxType,
      String propertyType, String homeOrdinal, BigDecimal area, LocalDateTime asOf) {
    Map<String, Object> r = mapper.findActiveTierBracket(
        tenantId, jurisdiction, taxType, propertyType, homeOrdinal, area, asOf);
    if (r == null) {
      return null;
    }
    return new RuleMatch(
        taxType,
        toBigDecimal(col(r, "tax_rate")),
        ((Number) col(r, "version_no")).intValue());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static BigDecimal toBigDecimal(Object val) {
    if (val instanceof BigDecimal bd) return bd;
    return val == null ? BigDecimal.ZERO : new BigDecimal(val.toString());
  }

  private static Object col(Map<String, Object> row, String key) {
    return row.containsKey(key) ? row.get(key) : row.get(key.toUpperCase(Locale.ROOT));
  }
}
