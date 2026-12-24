package com.company.alop.ownersettlement.domain.model;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import java.time.Instant;
import java.util.Objects;

/**
 * Value object linking an approved OwnerStatement to an OwnerPayable in the AP bounded context.
 * Enforces INV-OS-3 ({@code sourceType = OWNER_SETTLEMENT}, {@code sourceId = statementId})
 * and INV-OS-7 (payout is executed strictly by AP, never by OwnerSettlement).
 */
public record OwnerPayableLink(
    long statementId,
    String sourceType,
    String sourceId,
    Long apPayableId,
    OwnerPayableStatus status,
    Instant confirmedAt) {

  public static final String AP_SOURCE_TYPE = "OWNER_SETTLEMENT";

  public OwnerPayableLink {
    if (statementId <= 0) {
      throw new IllegalArgumentException("statementId must be positive");
    }
    Objects.requireNonNull(sourceType, "sourceType must not be null");
    Objects.requireNonNull(sourceId, "sourceId must not be null");
    Objects.requireNonNull(status, "status must not be null");
  }

  public static OwnerPayableLink pendingFor(long statementId) {
    return new OwnerPayableLink(
        statementId, AP_SOURCE_TYPE, Long.toString(statementId), null, OwnerPayableStatus.PENDING, null);
  }

  public OwnerPayableLink confirm(long payableId, OwnerPayableStatus newStatus, Instant at) {
    if (payableId <= 0) {
      throw new IllegalArgumentException("apPayableId must be positive");
    }
    return new OwnerPayableLink(
        this.statementId,
        this.sourceType,
        this.sourceId,
        payableId,
        Objects.requireNonNull(newStatus, "newStatus must not be null"),
        Objects.requireNonNull(at, "confirmedAt must not be null"));
  }
}
