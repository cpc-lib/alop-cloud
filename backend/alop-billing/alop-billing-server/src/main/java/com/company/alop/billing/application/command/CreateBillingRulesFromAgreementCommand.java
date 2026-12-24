package com.company.alop.billing.application.command;

import java.time.LocalDate;

public record CreateBillingRulesFromAgreementCommand(
    long tenantId,
    long agreementId,
    int agreementSnapshotVersion,
    LocalDate startDate,
    LocalDate endDate,
    String idempotencyKey) {
  public CreateBillingRulesFromAgreementCommand {
    if (tenantId <= 0 || agreementId <= 0 || agreementSnapshotVersion <= 0
        || startDate == null || endDate == null || endDate.isBefore(startDate)) {
      throw new IllegalArgumentException("Invalid CreateBillingRulesFromAgreementCommand");
    }
  }
}
