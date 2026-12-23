package com.company.alop.billing.domain.utility;

import com.company.alop.billing.api.enums.UtilityUsagePeriodStatus;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

public final class UtilityUsagePeriod {
  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final Long agreementItemId;
  private final long resourceUnitId;
  private final long meterId;
  private final String utilityType;
  private final Instant periodStart;
  private final Instant periodEnd;
  private final long startReadingId;
  private final long endReadingId;
  private final BigDecimal startValue;
  private final BigDecimal endValue;
  private final BigDecimal meterMultiplier;
  private final BigDecimal allocationFactor;
  private final BigDecimal rawUsage;
  private final BigDecimal adjustedUsage;
  private final BigDecimal billableUsage;
  private final long tariffPlanId;
  private final int tariffVersion;
  private Long correctionOfUsagePeriodId;
  private final String calculationTraceJson;
  private UtilityUsagePeriodStatus status = UtilityUsagePeriodStatus.DRAFT;

  public UtilityUsagePeriod(long id, long tenantId, long agreementId, Long agreementItemId,
      long resourceUnitId, long meterId, String utilityType, Instant periodStart, Instant periodEnd,
      long startReadingId, long endReadingId, BigDecimal startValue, BigDecimal endValue,
      BigDecimal meterMultiplier, BigDecimal allocationFactor, long tariffPlanId, int tariffVersion,
      String calculationTraceJson) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || resourceUnitId <= 0 || meterId <= 0
        || utilityType == null || utilityType.isBlank() || periodStart == null || periodEnd == null
        || !periodStart.isBefore(periodEnd) || startReadingId <= 0 || endReadingId <= 0
        || startValue == null || endValue == null || startValue.signum() < 0 || endValue.compareTo(startValue) < 0
        || meterMultiplier == null || meterMultiplier.signum() <= 0 || tariffPlanId <= 0 || tariffVersion <= 0
        || calculationTraceJson == null || calculationTraceJson.isBlank()
        || (allocationFactor != null && (allocationFactor.signum() < 0 || allocationFactor.compareTo(BigDecimal.ONE) > 0))) {
      throw new BillingDomainException("UTILITY_USAGE_INVALID", "Utility usage period fields are invalid");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.agreementItemId = agreementItemId;
    this.resourceUnitId = resourceUnitId;
    this.meterId = meterId;
    this.utilityType = utilityType.trim().toUpperCase();
    this.periodStart = periodStart;
    this.periodEnd = periodEnd;
    this.startReadingId = startReadingId;
    this.endReadingId = endReadingId;
    this.startValue = startValue;
    this.endValue = endValue;
    this.meterMultiplier = meterMultiplier;
    this.allocationFactor = allocationFactor;
    this.rawUsage = endValue.subtract(startValue).multiply(meterMultiplier).setScale(6, RoundingMode.HALF_UP);
    this.adjustedUsage = rawUsage.multiply(allocationFactor == null ? BigDecimal.ONE : allocationFactor)
        .setScale(6, RoundingMode.HALF_UP);
    this.billableUsage = adjustedUsage;
    this.tariffPlanId = tariffPlanId;
    this.tariffVersion = tariffVersion;
    this.correctionOfUsagePeriodId = null;
    this.calculationTraceJson = calculationTraceJson;
  }

  public void calculate() {
    transition(UtilityUsagePeriodStatus.DRAFT, UtilityUsagePeriodStatus.CALCULATED,
        "UTILITY_USAGE_CALCULATE_INVALID_STATE");
  }

  public void requireReview() {
    transition(UtilityUsagePeriodStatus.CALCULATED, UtilityUsagePeriodStatus.REVIEW_REQUIRED,
        "UTILITY_USAGE_REVIEW_INVALID_STATE");
  }

  public void verify() {
    if (status != UtilityUsagePeriodStatus.CALCULATED && status != UtilityUsagePeriodStatus.REVIEW_REQUIRED) {
      throw new BillingDomainException("UTILITY_USAGE_VERIFY_INVALID_STATE", "Usage period cannot be verified");
    }
    status = UtilityUsagePeriodStatus.VERIFIED;
  }

  public void bill() {
    transition(UtilityUsagePeriodStatus.VERIFIED, UtilityUsagePeriodStatus.BILLED,
        "UTILITY_USAGE_BILL_INVALID_STATE");
  }

  public void correct() {
    transition(UtilityUsagePeriodStatus.BILLED, UtilityUsagePeriodStatus.CORRECTED,
        "UTILITY_USAGE_CORRECT_INVALID_STATE");
  }

  public UtilityUsagePeriod correctedCopy(long newId, long newEndReadingId,
      BigDecimal newEndValue, String reason) {
    if (status != UtilityUsagePeriodStatus.BILLED) {
      throw new BillingDomainException("UTILITY_USAGE_CORRECT_INVALID_STATE", "Only billed usage can be corrected");
    }
    if (newEndReadingId <= 0 || newEndValue == null || newEndValue.compareTo(startValue) < 0
        || reason == null || reason.isBlank()) {
      throw new BillingDomainException("UTILITY_USAGE_CORRECTION_INVALID", "Corrected usage fields are invalid");
    }
    UtilityUsagePeriod copy = new UtilityUsagePeriod(
        newId, tenantId, agreementId, agreementItemId, resourceUnitId, meterId, utilityType,
        periodStart, periodEnd, startReadingId, newEndReadingId, startValue, newEndValue,
        meterMultiplier, allocationFactor, tariffPlanId, tariffVersion,
        "{\"correctionOfUsagePeriodId\":" + id + ",\"reason\":\""
            + reason.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}");
    copy.correctionOfUsagePeriodId = id;
    status = UtilityUsagePeriodStatus.CORRECTED;
    return copy;
  }

  public void cancel() {
    transition(UtilityUsagePeriodStatus.DRAFT, UtilityUsagePeriodStatus.CANCELLED,
        "UTILITY_USAGE_CANCEL_INVALID_STATE");
  }

  public boolean isBillable() {
    return status == UtilityUsagePeriodStatus.VERIFIED && billableUsage.signum() >= 0;
  }

  private void transition(UtilityUsagePeriodStatus expected, UtilityUsagePeriodStatus target, String code) {
    if (status != expected) {
      throw new BillingDomainException(code, "Invalid utility usage period state transition");
    }
    status = target;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public Long agreementItemId() { return agreementItemId; }
  public long resourceUnitId() { return resourceUnitId; }
  public long meterId() { return meterId; }
  public String utilityType() { return utilityType; }
  public Instant periodStart() { return periodStart; }
  public Instant periodEnd() { return periodEnd; }
  public long startReadingId() { return startReadingId; }
  public long endReadingId() { return endReadingId; }
  public BigDecimal startValue() { return startValue; }
  public BigDecimal endValue() { return endValue; }
  public BigDecimal meterMultiplier() { return meterMultiplier; }
  public BigDecimal rawUsage() { return rawUsage; }
  public BigDecimal adjustedUsage() { return adjustedUsage; }
  public BigDecimal billableUsage() { return billableUsage; }
  public long tariffPlanId() { return tariffPlanId; }
  public int tariffVersion() { return tariffVersion; }
  public Long correctionOfUsagePeriodId() { return correctionOfUsagePeriodId; }
  public String calculationTraceJson() { return calculationTraceJson; }
  public UtilityUsagePeriodStatus status() { return status; }
}
