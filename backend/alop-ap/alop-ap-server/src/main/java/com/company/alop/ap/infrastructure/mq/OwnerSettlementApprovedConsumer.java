package com.company.alop.ap.infrastructure.mq;

import com.company.alop.ap.application.saga.OwnerSettlementPayableSagaCoordinator;
import com.company.alop.ap.domain.model.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * MQ consumer adapter for {@code owner-settlement.statement.approved.v1}.
 * Ensures owner settlement obligations always flow through AP instead of direct payout.
 */
public class OwnerSettlementApprovedConsumer {
  public static final String EVENT_NAME = "owner-settlement.statement.approved.v1";

  private final OwnerSettlementPayableSagaCoordinator sagaCoordinator;

  public OwnerSettlementApprovedConsumer(OwnerSettlementPayableSagaCoordinator sagaCoordinator) {
    this.sagaCoordinator = Objects.requireNonNull(sagaCoordinator, "sagaCoordinator must not be null");
  }

  public record OwnerSettlementApprovedMessage(
      String eventId,
      long tenantId,
      long statementId,
      long ownerSupplierId,
      String currency,
      BigDecimal approvedAmount,
      LocalDate dueDate) {}

  public OwnerSettlementPayableSagaCoordinator.Outcome handle(OwnerSettlementApprovedMessage msg) {
    Objects.requireNonNull(msg, "msg must not be null");
    if (msg.eventId() == null || msg.eventId().isBlank()) {
      throw new IllegalArgumentException("eventId is required");
    }
    if (msg.tenantId() <= 0 || msg.statementId() <= 0 || msg.ownerSupplierId() <= 0) {
      throw new IllegalArgumentException("tenantId, statementId, and ownerSupplierId must be positive");
    }
    Objects.requireNonNull(msg.approvedAmount(), "approvedAmount must not be null");
    Objects.requireNonNull(msg.dueDate(), "dueDate must not be null");
    return sagaCoordinator.onStatementApproved(
        msg.tenantId(),
        msg.statementId(),
        msg.ownerSupplierId(),
        new Money(msg.approvedAmount(), msg.currency()),
        msg.dueDate(),
        msg.eventId());
  }
}
