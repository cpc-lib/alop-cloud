package com.company.alop.ap.domain.policy;

import com.company.alop.ap.api.enums.PayoutStatus;
import java.util.Objects;

/**
 * Pure domain policy enforcing INV-AP-6 (payout reservation lifecycle):
 * reservation is kept on UNKNOWN, released on definitive FAILED/CLOSED, and confirmed on SUCCESS.
 */
public final class PayoutReservationPolicy {

  public enum Action {
    KEEP,
    CONFIRM,
    RELEASE
  }

  public Action decide(PayoutStatus status) {
    Objects.requireNonNull(status, "status must not be null");
    return switch (status) {
      case INITIATED, PROCESSING, UNKNOWN -> Action.KEEP;
      case SUCCESS -> Action.CONFIRM;
      case FAILED, CLOSED -> Action.RELEASE;
    };
  }

  public boolean canStartNewAttempt(PayoutStatus existingStatus) {
    if (existingStatus == null) {
      return true;
    }
    return existingStatus == PayoutStatus.FAILED || existingStatus == PayoutStatus.CLOSED;
  }

  public boolean canSwitchChannel(PayoutStatus existingStatus) {
    Objects.requireNonNull(existingStatus, "existingStatus must not be null");
    return existingStatus != PayoutStatus.UNKNOWN
        && existingStatus != PayoutStatus.PROCESSING
        && existingStatus != PayoutStatus.INITIATED;
  }
}
