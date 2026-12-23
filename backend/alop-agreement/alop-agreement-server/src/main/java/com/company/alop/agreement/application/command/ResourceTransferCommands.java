package com.company.alop.agreement.application.command;

import java.math.BigDecimal;
import java.time.Instant;

/** Resource transfer command set. */
public final class ResourceTransferCommands {

  private ResourceTransferCommands() {}

  public enum Action {
    HOLD_TARGET,
    REQUEST_APPROVAL,
    APPROVE,
    START_SIGNATURE,
    SCHEDULE,
    START_EXECUTION,
    COMPLETE,
    CANCEL,
    FAIL
  }

  public record CreateResourceTransferCommand(
      long tenantId, long transferId, String transferNo, long agreementId, long customerId,
      long fromResourceUnitId, long toResourceUnitId, Instant requestedEffectiveAt,
      String reasonType, String reason, boolean targetTenantSafe, boolean targetConflictFree,
      Instant now) {}

  public record QuoteResourceTransferCommand(
      long tenantId, long transferId, int expectedVersion, BigDecimal priceDifference,
      BigDecimal depositDifference, Instant now) {}

  public record ResourceTransferActionCommand(
      long tenantId, long transferId, int expectedVersion, Action action,
      String workflowInstanceId, Instant actualEffectiveAt, Instant now) {}
}
