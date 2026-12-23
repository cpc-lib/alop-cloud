package com.company.alop.ap.domain.payable;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.domain.model.ApDomainException;

/** Canonical AP Payable state transitions from state-machines.yaml. */
public final class PayableStateMachine {
  public enum Trigger {
    PARTIAL_PAY,
    PAY,
    OVERDUE,
    SETTLE,
    CANCEL,
    WRITE_OFF
  }

  private PayableStateMachine() {}

  public static PayableStatus transition(PayableStatus current, Trigger trigger) {
    PayableStatus next = switch (current) {
      case OPEN -> switch (trigger) {
        case PARTIAL_PAY -> PayableStatus.PARTIALLY_PAID;
        case PAY -> PayableStatus.PAID;
        case OVERDUE -> PayableStatus.OVERDUE;
        case CANCEL -> PayableStatus.CANCELLED;
        case WRITE_OFF -> PayableStatus.WRITTEN_OFF;
        default -> null;
      };
      case PARTIALLY_PAID -> switch (trigger) {
        case PAY -> PayableStatus.PAID;
        case OVERDUE -> PayableStatus.OVERDUE;
        default -> null;
      };
      case OVERDUE -> switch (trigger) {
        case SETTLE -> PayableStatus.PAID;
        case WRITE_OFF -> PayableStatus.WRITTEN_OFF;
        default -> null;
      };
      case PAID, CANCELLED, WRITTEN_OFF -> null;
    };
    if (next == null) {
      throw new ApDomainException(
          "AP_INVALID_STATE_TRANSITION", current + " cannot process " + trigger);
    }
    return next;
  }
}
