package com.company.alop.agreement.application.command;

import com.company.alop.agreement.api.enums.AgreementChangeType;
import java.time.Instant;

/** Renewal / change commands. */
public final class AgreementRenewalCommands {

  private AgreementRenewalCommands() {}

  public record CreateRenewalCommand(
      long tenantId, long renewalPriorityId, long agreementId, long resourceUnitId,
      Instant priorityStart, Instant priorityEnd, String priorityMode, Instant now) {}

  public record CreateAgreementChangeCommand(
      long tenantId, long changeId, long agreementId, String changeNo,
      AgreementChangeType changeType, Instant effectiveDate, String reason,
      String beforeSnapshot, String afterSnapshot, String workflowInstanceId, Instant now) {}
}
