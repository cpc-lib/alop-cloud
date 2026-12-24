package com.company.alop.ownersettlement.domain.settlementrule;

import com.company.alop.ownersettlement.api.enums.SettlementRuleStatus;
import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import com.company.alop.ownersettlement.domain.model.DateRange;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Versioned calculation rule attached to an {@code OwnerOperatingAgreement}.
 * Rule version is snapshotted into {@code calculationTraceJson} at calculate time (INV-OS-2).
 */
public final class SettlementRule {

  private final long id;
  private final long tenantId;
  private final long ownerOperatingAgreementId;
  private final SettlementRuleType ruleType;
  private final String ruleJson;
  private final SettlementRuleSpec spec;
  private final DateRange effectivePeriod;
  private final int versionNo;
  private SettlementRuleStatus status;

  public SettlementRule(
      long id,
      long tenantId,
      long ownerOperatingAgreementId,
      SettlementRuleType ruleType,
      String ruleJson,
      SettlementRuleSpec spec,
      LocalDate effectiveFrom,
      LocalDate effectiveTo,
      int versionNo,
      SettlementRuleStatus status) {
    if (tenantId <= 0 || ownerOperatingAgreementId <= 0) {
      throw new IllegalArgumentException("tenantId and ownerOperatingAgreementId must be positive");
    }
    if (versionNo <= 0) {
      throw new IllegalArgumentException("versionNo must be positive");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.ownerOperatingAgreementId = ownerOperatingAgreementId;
    this.ruleType = Objects.requireNonNull(ruleType, "ruleType must not be null");
    this.ruleJson = (ruleJson == null || ruleJson.isBlank()) ? "{}" : ruleJson;
    this.spec = Objects.requireNonNull(spec, "spec must not be null");
    this.spec.validateFor(ruleType);
    this.effectivePeriod = new DateRange(effectiveFrom, effectiveTo);
    this.versionNo = versionNo;
    this.status = Objects.requireNonNull(status, "status must not be null");
  }

  public boolean isActive() {
    return status == SettlementRuleStatus.ACTIVE;
  }

  public boolean isEffectiveOn(LocalDate businessDate) {
    return isActive() && effectivePeriod.contains(businessDate);
  }

  public boolean conflictsWith(SettlementRule other) {
    Objects.requireNonNull(other, "other must not be null");
    if (!this.isActive() || !other.isActive()) {
      return false;
    }
    return this.tenantId == other.tenantId
        && this.ownerOperatingAgreementId == other.ownerOperatingAgreementId
        && this.effectivePeriod.overlaps(other.effectivePeriod);
  }

  public void supersede() {
    this.status = SettlementRuleStatus.SUPERSEDED;
  }

  /** Immutable snapshot JSON recorded inside {@code calculationTraceJson} (INV-OS-2). */
  public String snapshotJson() {
    return "{\"ruleId\":" + id
        + ",\"agreementId\":" + ownerOperatingAgreementId
        + ",\"ruleType\":\"" + ruleType.name()
        + "\",\"versionNo\":" + versionNo
        + ",\"ruleJson\":" + ruleJson
        + "}";
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long ownerOperatingAgreementId() { return ownerOperatingAgreementId; }
  public SettlementRuleType ruleType() { return ruleType; }
  public String ruleJson() { return ruleJson; }
  public SettlementRuleSpec spec() { return spec; }
  public DateRange effectivePeriod() { return effectivePeriod; }
  public LocalDate effectiveFrom() { return effectivePeriod.start(); }
  public LocalDate effectiveTo() { return effectivePeriod.end(); }
  public int versionNo() { return versionNo; }
  public SettlementRuleStatus status() { return status; }
}
