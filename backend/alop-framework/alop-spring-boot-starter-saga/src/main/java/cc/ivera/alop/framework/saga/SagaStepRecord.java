package cc.ivera.alop.framework.saga;

import java.time.Instant;
import java.util.Objects;

/** Persisted step row of a saga instance, unique per {@code (tenantId, sagaId, stepName)}. */
public record SagaStepRecord(
    long sagaId,
    long tenantId,
    String stepName,
    int stepSeq,
    SagaStepStatus status,
    int attemptCount,
    String lastError,
    Instant executedAt) {

  public SagaStepRecord {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("step tenantId must be positive");
    }
    if (sagaId <= 0) {
      throw new IllegalArgumentException("step sagaId must be positive");
    }
    Objects.requireNonNull(stepName, "stepName must not be null");
    Objects.requireNonNull(status, "status must not be null");
  }
}
