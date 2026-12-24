package com.company.alop.iam.application.saga;

import com.company.alop.iam.domain.model.IamDomainException;
import com.company.alop.iam.domain.model.IamErrorCodes;
import java.util.Objects;

/** Persistent saga state model tracking tenant IAM provisioning idempotent steps. */
public final class TenantProvisioningSagaState {

  public enum Step {
    INITIATED,
    USER_CREATED,
    MEMBERSHIP_CREATED,
    ROLE_ASSIGNED,
    COMPLETED,
    FAILED;

    public boolean canTransitionTo(Step next) {
      if (next == null) {
        return false;
      }
      if (this == COMPLETED || this == FAILED) {
        return false;
      }
      if (next == FAILED) {
        return true;
      }
      return switch (this) {
        case INITIATED -> next == USER_CREATED;
        case USER_CREATED -> next == MEMBERSHIP_CREATED;
        case MEMBERSHIP_CREATED -> next == ROLE_ASSIGNED;
        case ROLE_ASSIGNED -> next == COMPLETED;
        default -> false;
      };
    }
  }

  private final String requestId;
  private final long tenantId;
  private Step step;
  private String lastErrorCode;

  public TenantProvisioningSagaState(String requestId, long tenantId) {
    if (requestId == null || requestId.isBlank()) {
      throw new IllegalArgumentException("requestId is required");
    }
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    this.requestId = requestId.trim();
    this.tenantId = tenantId;
    this.step = Step.INITIATED;
  }

  public void advanceTo(Step next) {
    Objects.requireNonNull(next, "next step must not be null");
    if (!step.canTransitionTo(next)) {
      throw new IamDomainException(
          IamErrorCodes.SAGA_INVALID_TRANSITION,
          409,
          "Invalid tenant provisioning saga transition: " + step + " -> " + next);
    }
    this.step = next;
  }

  public void fail(String errorCode) {
    if (!step.canTransitionTo(Step.FAILED)) {
      throw new IamDomainException(
          IamErrorCodes.SAGA_INVALID_TRANSITION,
          409,
          "Cannot fail tenant provisioning saga in terminal step: " + step);
    }
    this.step = Step.FAILED;
    this.lastErrorCode = errorCode == null || errorCode.isBlank() ? "PROVISIONING_FAILED" : errorCode.trim();
  }

  public String requestId() {
    return requestId;
  }

  public long tenantId() {
    return tenantId;
  }

  public Step step() {
    return step;
  }

  public String lastErrorCode() {
    return lastErrorCode;
  }
}
