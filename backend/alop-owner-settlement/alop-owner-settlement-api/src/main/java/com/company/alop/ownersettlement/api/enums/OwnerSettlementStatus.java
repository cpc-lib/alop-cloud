package com.company.alop.ownersettlement.api.enums;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Owner Settlement state machine statuses (spec/alop-v7.0/02-domain/owner-settlement/STATE-MACHINE.md).
 *
 * <p>Primary flow: DRAFT -> CALCULATED -> REVIEWING -> APPROVED -> PAYABLE_CREATED -> PAYING -> PAID -> CLOSED
 * <br>Review loop: REVIEWING -> REJECTED -> DRAFT
 * <br>Unknown payout: PAYING -> UNKNOWN -> PAID / FAILED
 * <br>Cancellation: APPROVED -> CANCELLED (only before payable creation and with audit)
 */
public enum OwnerSettlementStatus {
  DRAFT,
  CALCULATED,
  REVIEWING,
  REJECTED,
  APPROVED,
  CANCELLED,
  PAYABLE_CREATED,
  PAYING,
  UNKNOWN,
  PAID,
  FAILED,
  CLOSED;

  private static final Map<OwnerSettlementStatus, Set<OwnerSettlementStatus>> TRANSITIONS =
      new EnumMap<>(OwnerSettlementStatus.class);

  static {
    TRANSITIONS.put(DRAFT, EnumSet.of(CALCULATED));
    TRANSITIONS.put(CALCULATED, EnumSet.of(REVIEWING));
    TRANSITIONS.put(REVIEWING, EnumSet.of(APPROVED, REJECTED));
    TRANSITIONS.put(REJECTED, EnumSet.of(DRAFT));
    TRANSITIONS.put(APPROVED, EnumSet.of(PAYABLE_CREATED, CANCELLED));
    TRANSITIONS.put(PAYABLE_CREATED, EnumSet.of(PAYING));
    TRANSITIONS.put(PAYING, EnumSet.of(PAID, UNKNOWN, FAILED));
    TRANSITIONS.put(UNKNOWN, EnumSet.of(PAID, FAILED));
    TRANSITIONS.put(PAID, EnumSet.of(CLOSED));
    TRANSITIONS.put(FAILED, EnumSet.noneOf(OwnerSettlementStatus.class));
    TRANSITIONS.put(CANCELLED, EnumSet.noneOf(OwnerSettlementStatus.class));
    TRANSITIONS.put(CLOSED, EnumSet.noneOf(OwnerSettlementStatus.class));
  }

  public boolean canTransitionTo(OwnerSettlementStatus target) {
    if (target == null) {
      return false;
    }
    return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
  }

  public boolean isImmutableBatchState() {
    return this != DRAFT;
  }

  public boolean isClosed() {
    return this == CLOSED || this == CANCELLED;
  }
}
