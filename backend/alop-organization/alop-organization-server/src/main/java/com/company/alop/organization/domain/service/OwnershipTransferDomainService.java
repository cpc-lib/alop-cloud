package com.company.alop.organization.domain.service;

import com.company.alop.organization.api.enums.OwnershipBusinessType;
import com.company.alop.organization.domain.event.CustomerOwnerChangedDomainEvent;
import com.company.alop.organization.domain.event.DomainEvent;
import com.company.alop.organization.domain.event.ResourceOwnerChangedDomainEvent;
import com.company.alop.organization.domain.resourceresponsibility.OwnershipHistory;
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
