package com.company.alop.agreement.application.command;

import java.math.BigDecimal;
import java.time.Instant;

/** Handover order commands (MOVE_IN / MOVE_OUT). */
public final class HandoverCommands {

  private HandoverCommands() {}

  public record CreateHandoverCommand(
      long tenantId, long handoverId, String handoverNo, long agreementId, String handoverType,
      Instant plannedAt, Instant now) {}

  public record AddHandoverItemCommand(
      long tenantId, long itemId, long handoverOrderId, String itemType, String itemName,
      String beforeValue, String afterValue, BigDecimal amount, Long evidenceFileId,
      Instant now) {}

  public record CompleteHandoverCommand(
      long tenantId, long handoverOrderId, long signedFileId, Instant now) {}
}
