package com.company.alop.billing.domain.billingplan;

import com.company.alop.billing.api.enums.BillingPlanStatus;
import com.company.alop.billing.domain.model.BillingDomainException;

public final class BillingPlan {
  private final long id;
  private final long tenantId;
  private final long agreementId;
  private final int planVersion;
  private BillingPlanStatus status = BillingPlanStatus.DRAFT;

  public BillingPlan(long id, long tenantId, long agreementId, int planVersion) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || planVersion <= 0) {
      throw new BillingDomainException("BILLING_PLAN_INVALID", "Billing plan identity is invalid");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.agreementId = agreementId;
    this.planVersion = planVersion;
  }

  public void activate() {
    transition(BillingPlanStatus.DRAFT, BillingPlanStatus.ACTIVE, "BILLING_PLAN_ACTIVATE_INVALID_STATE");
  }

  public void complete() {
    transition(BillingPlanStatus.ACTIVE, BillingPlanStatus.COMPLETED, "BILLING_PLAN_COMPLETE_INVALID_STATE");
  }

  public void cancel() {
    if (status != BillingPlanStatus.DRAFT && status != BillingPlanStatus.ACTIVE) {
      throw new BillingDomainException("BILLING_PLAN_CANCEL_INVALID_STATE", "Billing plan cannot be cancelled");
    }
    status = BillingPlanStatus.CANCELLED;
  }

  public void cancelFutureOnly() {
    transition(BillingPlanStatus.ACTIVE, BillingPlanStatus.CANCELLED, "BILLING_PLAN_CANCEL_INVALID_STATE");
  }

  private void transition(BillingPlanStatus expected, BillingPlanStatus target, String code) {
    if (status != expected) {
      throw new BillingDomainException(code, "Invalid billing plan state transition");
    }
    status = target;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public long agreementId() { return agreementId; }
  public int planVersion() { return planVersion; }
  public BillingPlanStatus status() { return status; }
}
