package com.company.alop.ap.domain.paymentrequest;

import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.domain.model.ApDomainException;

/** Canonical AP PaymentRequest state transitions. */
public final class PaymentRequestStateMachine {
  public enum Trigger {
    SUBMIT,
    APPROVE,
    BEGIN_PROCESSING,
    SUCCESS,
    FAILED,
    UNKNOWN,
    RESOLVE_SUCCESS,
    RESOLVE_FAILED,
    REJECT
  }

  private PaymentRequestStateMachine() {}

  public static PaymentRequestStatus transition(PaymentRequestStatus current, Trigger trigger) {
    PaymentRequestStatus next = switch (current) {
      case DRAFT -> trigger == Trigger.SUBMIT ? PaymentRequestStatus.PENDING_APPROVAL : null;
      case PENDING_APPROVAL -> switch (trigger) {
        case APPROVE -> PaymentRequestStatus.APPROVED;
        case REJECT -> PaymentRequestStatus.REJECTED;
        default -> null;
      };
      case APPROVED -> trigger == Trigger.BEGIN_PROCESSING ? PaymentRequestStatus.PROCESSING : null;
      case PROCESSING -> switch (trigger) {
        case SUCCESS -> PaymentRequestStatus.SUCCESS;
        case FAILED -> PaymentRequestStatus.FAILED;
        case UNKNOWN -> PaymentRequestStatus.UNKNOWN;
        default -> null;
      };
      case UNKNOWN -> switch (trigger) {
        case RESOLVE_SUCCESS -> PaymentRequestStatus.SUCCESS;
        case RESOLVE_FAILED -> PaymentRequestStatus.FAILED;
        default -> null;
      };
      case SUCCESS, FAILED, REJECTED, CANCELLED -> null;
    };
    if (next == null) {
      throw new ApDomainException(
          "AP_INVALID_STATE_TRANSITION", current + " cannot process " + trigger);
    }
    return next;
  }
}
