package cc.ivera.alop.organization.domain.service;

import cc.ivera.alop.organization.api.enums.OwnershipBusinessType;
import cc.ivera.alop.organization.domain.event.CustomerOwnerChangedDomainEvent;
import cc.ivera.alop.organization.domain.event.DomainEvent;
import cc.ivera.alop.organization.domain.event.ResourceOwnerChangedDomainEvent;
import cc.ivera.alop.organization.domain.resourceresponsibility.OwnershipHistory;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain service executing effective-dated ownership transfers and producing matching domain events.
 */
public class OwnershipTransferDomainService {

  public record TransferResult(OwnershipHistory history, DomainEvent event) {
  }

  public TransferResult transfer(
      long historyId,
      long tenantId,
      OwnershipBusinessType businessType,
      long businessId,
      Long oldOwnerId,
      Long newOwnerId,
      String reason,
      long changedBy,
      Instant changedAt,
      Instant effectiveFrom,
      Instant effectiveTo) {
    Objects.requireNonNull(businessType, "businessType must not be null");
    Objects.requireNonNull(changedAt, "changedAt must not be null");

    OwnershipHistory history = OwnershipHistory.recordTransfer(
        historyId,
        tenantId,
        businessType,
        businessId,
        oldOwnerId,
        newOwnerId,
        reason,
        changedBy,
        changedAt,
        effectiveFrom,
        effectiveTo);

    DomainEvent event = businessType == OwnershipBusinessType.CUSTOMER
        ? new CustomerOwnerChangedDomainEvent(
            tenantId, businessId, oldOwnerId, newOwnerId, history.reason(), changedBy, changedAt)
        : new ResourceOwnerChangedDomainEvent(
            tenantId, businessType.name(), businessId, oldOwnerId, newOwnerId, history.reason(), changedBy, changedAt);

    return new TransferResult(history, event);
  }
}
