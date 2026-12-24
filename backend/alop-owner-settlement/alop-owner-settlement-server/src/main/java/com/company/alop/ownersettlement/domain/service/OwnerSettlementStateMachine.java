package com.company.alop.ownersettlement.domain.service;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import java.util.Objects;

/** Centralized state-machine transition validator matching {@code STATE-MACHINE.md}. */
public final class OwnerSettlementStateMachine {

  public OwnerSettlementStatus transition(OwnerSettlementStatus current, OwnerSettlementStatus target) {
    Objects.requireNonNull(current, "current must not be null");
    Objects.requireNonNull(target, "target must not be null");
    if (!current.canTransitionTo(target)) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_INVALID_STATE_TRANSITION,
          false,
          "Illegal OwnerSettlement state transition: " + current + " -> " + target);
    }
    return target;
  }
}
