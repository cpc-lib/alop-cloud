package com.company.alop.reservation.domain.policy;

import com.company.alop.reservation.api.enums.ReservationStatus;
import java.util.Objects;

/**
 * Enforces V7.0 §11 closure condition: late successful deposits after expiry or terminal state
 * must create an {@code ORPHAN_RESERVATION_PAYMENT} task and never auto-reactivate the reservation.
 */
public final class LateDepositPolicy {

  public static final String ORPHAN_TASK_TYPE = "ORPHAN_RESERVATION_PAYMENT";

  public enum Outcome {
    APPLY_DEPOSIT,
    CREATE_ORPHAN_PAYMENT_TASK
  }

  public record Decision(Outcome outcome, String taskType, String reason) {
    public boolean isOrphan() {
      return outcome == Outcome.CREATE_ORPHAN_PAYMENT_TASK;
    }
  }

  private LateDepositPolicy() {
  }

  public static Decision evaluate(ReservationStatus currentStatus) {
    Objects.requireNonNull(currentStatus, "currentStatus must not be null");
    return switch (currentStatus) {
      case HELD, CONFIRMED -> new Decision(Outcome.APPLY_DEPOSIT, null, "Reservation is active");
      case EXPIRED, CANCELLED, CONVERTED -> new Decision(
          Outcome.CREATE_ORPHAN_PAYMENT_TASK,
          ORPHAN_TASK_TYPE,
          "Terminal reservation status " + currentStatus + " cannot be auto-reactivated");
      case PENDING -> new Decision(
          Outcome.CREATE_ORPHAN_PAYMENT_TASK,
          ORPHAN_TASK_TYPE,
          "Reservation is not yet HELD");
    };
  }
}
