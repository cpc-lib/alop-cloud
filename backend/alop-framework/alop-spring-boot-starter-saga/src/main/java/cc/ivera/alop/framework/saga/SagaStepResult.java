package cc.ivera.alop.framework.saga;

import java.util.Objects;

/**
 * Result of one step attempt.
 *
 * <p>{@code UNKNOWN} mirrors the V7.0 rule that an unobservable outcome must never be retried
 * blindly: the step is parked and the saga switches to manual intervention.
 */
public record SagaStepResult(Kind kind, String detail) {

  public enum Kind {
    COMPLETED,
    RETRYABLE_FAILURE,
    UNKNOWN
  }

  public SagaStepResult {
    Objects.requireNonNull(kind, "kind must not be null");
  }

  public static SagaStepResult completed() {
    return new SagaStepResult(Kind.COMPLETED, null);
  }

  public static SagaStepResult retryableFailure(String detail) {
    return new SagaStepResult(Kind.RETRYABLE_FAILURE, detail);
  }

  public static SagaStepResult unknown(String detail) {
    return new SagaStepResult(Kind.UNKNOWN, detail);
  }
}
