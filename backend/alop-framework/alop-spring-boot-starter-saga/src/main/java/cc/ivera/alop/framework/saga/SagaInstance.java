package cc.ivera.alop.framework.saga;

import java.time.Instant;
import java.util.Objects;

/**
 * Durable saga header row. One row per {@code (tenantId, sagaType, sagaKey)} business saga.
 *
 * @param attemptCount attempts consumed by the currently failing step, used for backoff decisions
 * @param nextRetryAt earliest instant the recovery job may re-drive this saga, {@code null} when not
 *     waiting
 */
public record SagaInstance(
    long id,
    long tenantId,
    String sagaType,
    String sagaKey,
    SagaStatus status,
    String payloadJson,
    int attemptCount,
    String lastError,
    Instant nextRetryAt,
    Instant createdAt,
    Instant updatedAt) {

  public SagaInstance {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("saga tenantId must be positive");
    }
    Objects.requireNonNull(sagaType, "sagaType must not be null");
    Objects.requireNonNull(sagaKey, "sagaKey must not be null");
    Objects.requireNonNull(status, "status must not be null");
  }

  public boolean isDueAt(Instant now) {
    return status.isAutoDrivable() && (nextRetryAt == null || !nextRetryAt.isAfter(now));
  }
}
