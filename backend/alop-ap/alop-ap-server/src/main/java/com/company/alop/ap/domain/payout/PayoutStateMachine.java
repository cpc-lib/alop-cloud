package com.company.alop.ap.domain.payout;

import com.company.alop.ap.api.enums.PayoutStatus;
import com.company.alop.ap.domain.model.ApDomainException;

/** Payout state machine with an explicit UNKNOWN query boundary. */
public final class PayoutStateMachine {
  public enum Trigger {
    START_PROCESSING,
    SUCCESS,
    FAILED,
    UNKNOWN,
    QUERY_SUCCESS,
    QUERY_FAILED,
    CLOSE,
    LATE_SUCCESS
  }

  private PayoutStateMachine() {}

  public static PayoutStatus transition(PayoutStatus current, Trigger trigger) {
    PayoutStatus next = switch (current) {
      case INITIATED -> trigger == Trigger.START_PROCESSING ? PayoutStatus.PROCESSING : null;
      case PROCESSING -> switch (trigger) {
        case SUCCESS -> PayoutStatus.SUCCESS;
        case FAILED -> PayoutStatus.FAILED;
        case UNKNOWN -> PayoutStatus.UNKNOWN;
        default -> null;
      };
      case UNKNOWN -> switch (trigger) {
        case QUERY_SUCCESS -> PayoutStatus.SUCCESS;
        case QUERY_FAILED -> PayoutStatus.FAILED;
        default -> null;
      };
      case SUCCESS, FAILED -> trigger == Trigger.CLOSE ? PayoutStatus.CLOSED : null;
      case CLOSED -> trigger == Trigger.LATE_SUCCESS ? PayoutStatus.SUCCESS : null;
    };
    if (next == null) {
      throw new ApDomainException(
          "AP_INVALID_STATE_TRANSITION", current + " cannot process " + trigger);
    }
    return next;
  }
}
