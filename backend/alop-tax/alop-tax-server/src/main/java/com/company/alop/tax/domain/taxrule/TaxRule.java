package com.company.alop.tax.domain.taxrule;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.domain.model.TaxErrors;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public final class TaxRule {

  private final long id;
  private final long tenantId;
  private final String jurisdictionCode;
  private final String taxCategoryCode;
  private final TaxMode taxMode;
  private BigDecimal taxRate;
  private final Instant effectiveFrom;
  private final Instant effectiveUntil;
  private final int versionNo;
  private TaxRuleStatus status;

  private TaxRule(long id, long tenantId, String jurisdictionCode, String taxCategoryCode,
      TaxMode taxMode, BigDecimal taxRate, Instant effectiveFrom, Instant effectiveUntil,
      int versionNo) {
    if (id <= 0 || tenantId < 0 || jurisdictionCode == null || jurisdictionCode.isBlank()
        || taxCategoryCode == null || taxCategoryCode.isBlank() || taxMode == null
        || taxRate == null || taxRate.signum() < 0 || effectiveFrom == null || versionNo <= 0
        || (effectiveUntil != null && !effectiveUntil.isAfter(effectiveFrom))) {
      throw new BusinessException(TaxErrors.INVALID_RULE);
    }
    this.id = id;
    this.tenantId = tenantId;
    this.jurisdictionCode = jurisdictionCode.trim();
    this.taxCategoryCode = taxCategoryCode.trim();
    this.taxMode = taxMode;
    this.taxRate = taxRate.setScale(8);
    this.effectiveFrom = effectiveFrom;
    this.effectiveUntil = effectiveUntil;
    this.versionNo = versionNo;
    this.status = TaxRuleStatus.DRAFT;
  }

  public static TaxRule draft(long id, long tenantId, String jurisdictionCode,
      String taxCategoryCode, TaxMode taxMode, BigDecimal taxRate, Instant effectiveFrom,
      Instant effectiveUntil, int versionNo) {
    return new TaxRule(id, tenantId, jurisdictionCode, taxCategoryCode, taxMode, taxRate,
        effectiveFrom, effectiveUntil, versionNo);
  }

  public static TaxRule reconstitute(long id, long tenantId, String jurisdictionCode,
      String taxCategoryCode, TaxMode taxMode, BigDecimal taxRate, Instant effectiveFrom,
      Instant effectiveUntil, int versionNo, TaxRuleStatus status) {
    Objects.requireNonNull(status, "status must not be null");
    TaxRule rule = new TaxRule(id, tenantId, jurisdictionCode, taxCategoryCode, taxMode, taxRate,
        effectiveFrom, effectiveUntil, versionNo);
    rule.status = status;
    return rule;
  }

  public void publish(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (status != TaxRuleStatus.DRAFT) {
      throw new BusinessException(TaxErrors.IMMUTABLE_RULE);
    }
    status = TaxRuleStatus.ACTIVE;
  }

  public void changeRate(BigDecimal newRate) {
    if (status != TaxRuleStatus.DRAFT) {
      throw new BusinessException(TaxErrors.IMMUTABLE_RULE);
    }
    if (newRate == null || newRate.signum() < 0) {
      throw new BusinessException(TaxErrors.INVALID_RULE);
    }
    taxRate = newRate.setScale(8);
  }

  public boolean isEffectiveAt(Instant at) {
    return status == TaxRuleStatus.ACTIVE
        && !at.isBefore(effectiveFrom)
        && (effectiveUntil == null || at.isBefore(effectiveUntil));
  }

  public boolean overlaps(TaxRule other) {
    Objects.requireNonNull(other, "other must not be null");
    if (tenantId != other.tenantId || !jurisdictionCode.equals(other.jurisdictionCode)
        || !taxCategoryCode.equals(other.taxCategoryCode)) {
      return false;
    }
    return before(effectiveFrom, other.effectiveUntil)
        && before(other.effectiveFrom, effectiveUntil);
  }

  private static boolean before(Instant left, Instant right) {
    return right == null || left.isBefore(right);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String jurisdictionCode() { return jurisdictionCode; }
  public String taxCategoryCode() { return taxCategoryCode; }
  public TaxMode taxMode() { return taxMode; }
  public BigDecimal taxRate() { return taxRate; }
  public Instant effectiveFrom() { return effectiveFrom; }
  public Instant effectiveUntil() { return effectiveUntil; }
  public int versionNo() { return versionNo; }
  public TaxRuleStatus status() { return status; }
}
