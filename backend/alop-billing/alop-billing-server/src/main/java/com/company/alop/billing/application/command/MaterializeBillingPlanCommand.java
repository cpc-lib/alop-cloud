package com.company.alop.billing.application.command;

public record MaterializeBillingPlanCommand(
    long tenantId,
    long agreementId,
    int agreementSnapshotVersion,
    boolean forceRebuild) {
  public MaterializeBillingPlanCommand {
    if (tenantId <= 0 || agreementId <= 0 || agreementSnapshotVersion <= 0) {
      throw new IllegalArgumentException("Invalid MaterializeBillingPlanCommand");
    }
  }
}
