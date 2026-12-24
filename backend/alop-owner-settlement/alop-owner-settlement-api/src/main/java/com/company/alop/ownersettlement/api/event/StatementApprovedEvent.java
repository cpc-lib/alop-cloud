package com.company.alop.ownersettlement.api.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Canonical event {@code owner-settlement.statement.approved.v1} emitted on ApproveOwnerStatement.
 * Consumers: {@code alop-ap} (creates OwnerPayable with sourceType=OWNER_SETTLEMENT, sourceId=statementId)
 * and {@code alop-notification}.
 */
public record StatementApprovedEvent(
    String eventId,
    String eventType,
    long tenantId,
    long statementId,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal payableAmount,
    String currency,
    List<Long> batchIds,
    List<String> ruleSnapshots,
    String idempotencyKey,
    Instant occurredAt) {

  public static final String EVENT_TYPE = "owner-settlement.statement.approved.v1";
}
