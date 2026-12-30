package cc.ivera.alop.framework.saga;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable saga state machine.
 *
 * <p>Progress is persisted after every step, so a crashed process resumes from the last committed
 * step instead of replaying the whole saga. Forward execution acquires an explicit fencing lease
 * before invoking any step, never re-runs a settled step, and never blindly retries a step whose
 * outcome is {@link SagaStepStatus#UNKNOWN}.
 */
public final class DurableSagaExecutor {

  private static final int DEFAULT_DIRECT_LEASE_SECONDS = 300;

  private final SagaStore store;
  private final SagaRetryPolicy retryPolicy;
  private final SagaAlertSink alertSink;
  private final Clock clock;

  public DurableSagaExecutor(SagaStore store) {
    this(store, SagaRetryPolicy.defaults(), SagaAlertSink.noop(), Clock.systemUTC());
  }

  public DurableSagaExecutor(SagaStore store, SagaRetryPolicy retryPolicy, SagaAlertSink alertSink,
      Clock clock) {
    this.store = Objects.requireNonNull(store, "store must not be null");
    this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy must not be null");
    this.alertSink = Objects.requireNonNull(alertSink, "alertSink must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Starts the saga when absent and drives it under a fencing lease until it completes, waits for retry or parks. */
  public SagaInstance advance(
      Connection connection, SagaDefinition definition, long tenantId, String sagaKey,
      String payloadJson) throws SQLException {
    Objects.requireNonNull(definition, "definition must not be null");
    Instant now = clock.instant();
    String claimToken = "saga-direct-" + UUID.randomUUID();
    Instant leaseUntil = now.plusSeconds(DEFAULT_DIRECT_LEASE_SECONDS);
    Optional<SagaInstance> claimed = store.createOrClaimForDrive(
        connection, tenantId, definition.type(), sagaKey, payloadJson, claimToken, now, leaseUntil);
    if (claimed.isEmpty()) {
      // Either already terminal or actively leased by another worker; return latest persisted snapshot without racing.
      return store.findByKey(connection, tenantId, definition.type(), sagaKey)
          .orElseThrow(() -> new IllegalStateException(
              "saga row vanished: " + definition.type() + "/" + sagaKey));
    }
    return drive(connection, definition, claimed.get(), claimToken);
  }

  /** Re-drives an already claimed saga; used by the recovery job. */
  SagaInstance drive(Connection connection, SagaDefinition definition, SagaInstance saga)
      throws SQLException {
    return drive(connection, definition, saga, null);
  }

  /** Re-drives an already claimed saga while enforcing fencing token ownership. */
  SagaInstance drive(
      Connection connection, SagaDefinition definition, SagaInstance saga, String claimToken)
      throws SQLException {
    if (saga.status().isTerminal()) {
      if (claimToken != null) {
        store.releaseClaim(connection, saga.tenantId(), saga.id(), claimToken);
      }
      return saga;
    }
    boolean completedTransition = false;
    try {
      if (saga.status() == SagaStatus.COMPENSATING) {
        SagaInstance out = compensateInternal(connection, definition, saga, claimToken);
        completedTransition = true;
        return out;
      }
      SagaInstance current = saga;
      Map<String, SagaStepRecord> persisted = stepsByName(connection, current);
      for (SagaDefinition.Step step : definition.steps()) {
        SagaStepRecord existing = persisted.get(step.name());
        if (existing != null && existing.status().isSettled()) {
          continue;
        }
        if (existing != null && existing.status() == SagaStepStatus.UNKNOWN) {
          // Never retried blindly: park the saga for manual resolution.
          SagaInstance out = parkForManualIntervention(connection, current, existing.lastError(), claimToken);
          completedTransition = true;
          return out;
        }
        if (claimToken != null && !store.holdsClaim(connection, current.tenantId(), current.id(), claimToken)) {
          completedTransition = true;
          return reloadLatest(connection, current);
        }
        int attempt = existing == null ? 1 : existing.attemptCount() + 1;
        Instant now = clock.instant();
        store.saveStep(connection,
            stepRecord(current, step, SagaStepStatus.RUNNING, attempt, null, now));
        SagaStepResult result = invoke(step, current, attempt);
        if (claimToken != null && !store.holdsClaim(connection, current.tenantId(), current.id(), claimToken)) {
          completedTransition = true;
          return reloadLatest(connection, current);
        }
        switch (result.kind()) {
          case COMPLETED -> {
            if (result.updatedPayloadJson() != null) {
              int payloadUpdated = store.updatePayloadFenced(connection, current.tenantId(),
                  current.id(), result.updatedPayloadJson(), claimToken, now);
              if (claimToken != null && payloadUpdated == 0) {
                completedTransition = true;
                return reloadLatest(connection, current);
              }
              current = new SagaInstance(current.id(), current.tenantId(), current.sagaType(),
                  current.sagaKey(), current.status(), result.updatedPayloadJson(),
                  current.attemptCount(), current.lastError(), current.nextRetryAt(),
                  current.createdAt(), now);
            }
            store.saveStep(connection,
                stepRecord(current, step, SagaStepStatus.SUCCEEDED, attempt, null, now));
          }
          case UNKNOWN -> {
            store.saveStep(connection,
                stepRecord(current, step, SagaStepStatus.UNKNOWN, attempt, result.detail(), now));
            SagaInstance out = parkForManualIntervention(connection, current, result.detail(), claimToken);
            completedTransition = true;
            return out;
          }
          case COMPENSATE -> {
            store.saveStep(connection,
                stepRecord(current, step, SagaStepStatus.FAILED, attempt, result.detail(), now));
            current = commitStatus(connection, current, SagaStatus.COMPENSATING, attempt,
                result.detail(), null, claimToken);
            if (current.status() != SagaStatus.COMPENSATING) {
              completedTransition = true;
              return current;
            }
            SagaInstance out = compensateInternal(connection, definition, current, claimToken);
            completedTransition = true;
            return out;
          }
          case RETRYABLE_FAILURE -> {
            if (attempt >= retryPolicy.maxAttempts()) {
              store.saveStep(connection,
                  stepRecord(current, step, SagaStepStatus.FAILED, attempt, result.detail(), now));
              SagaInstance out = parkForManualIntervention(connection, current, result.detail(), claimToken);
              completedTransition = true;
              return out;
            }
            store.saveStep(connection,
                stepRecord(current, step, SagaStepStatus.RETRY_WAIT, attempt, result.detail(), now));
            SagaInstance out = scheduleRetry(connection, current, attempt, result.detail(), now, claimToken);
            completedTransition = true;
            return out;
          }
          default -> throw new IllegalStateException("Unhandled step result: " + result.kind());
        }
      }
      SagaInstance out = commitStatus(connection, current, SagaStatus.COMPLETED, current.attemptCount(),
          null, null, claimToken);
      completedTransition = true;
      return out;
    } finally {
      if (!completedTransition && claimToken != null) {
        try {
          store.releaseClaim(connection, saga.tenantId(), saga.id(), claimToken);
        } catch (SQLException ignored) {
          // Lease will expire naturally if connection is broken.
        }
      }
    }
  }

  /** Compensates a running or completed saga in reverse step order. Idempotent for already compensated sagas. */
  public SagaInstance compensate(
      Connection connection, SagaDefinition definition, long tenantId, String sagaKey)
      throws SQLException {
    Objects.requireNonNull(definition, "definition must not be null");
    SagaInstance saga = store.findByKey(connection, tenantId, definition.type(), sagaKey)
        .orElseThrow(() -> new IllegalStateException(
            "saga not found: " + definition.type() + "/" + sagaKey));
    if (saga.status() == SagaStatus.COMPENSATED
        || saga.status() == SagaStatus.MANUAL_INTERVENTION) {
      return saga;
    }
    Instant now = clock.instant();
    String claimToken = "saga-comp-" + UUID.randomUUID();
    Optional<SagaInstance> claimed = store.claimForCompensation(
        connection, tenantId, saga.id(), claimToken, now, now.plusSeconds(DEFAULT_DIRECT_LEASE_SECONDS));
    if (claimed.isEmpty()) {
      return reloadLatest(connection, saga);
    }
    boolean done = false;
    try {
      SagaInstance out = compensateInternal(connection, definition, claimed.get(), claimToken);
      done = true;
      return out;
    } finally {
      if (!done) {
        try {
          store.releaseClaim(connection, tenantId, saga.id(), claimToken);
        } catch (SQLException ignored) {
        }
      }
    }
  }

  private SagaInstance compensateInternal(
      Connection connection, SagaDefinition definition, SagaInstance saga, String claimToken)
      throws SQLException {
    if (saga.status() == SagaStatus.COMPENSATED
        || saga.status() == SagaStatus.MANUAL_INTERVENTION) {
      if (claimToken != null) {
        store.releaseClaim(connection, saga.tenantId(), saga.id(), claimToken);
      }
      return saga;
    }
    SagaInstance current = saga;
    if (current.status() != SagaStatus.COMPENSATING) {
      current = commitStatus(connection, current, SagaStatus.COMPENSATING, current.attemptCount(),
          current.lastError(), null, claimToken);
      if (current.status() != SagaStatus.COMPENSATING) {
        return current;
      }
    }
    Map<String, SagaDefinition.Step> byName = new LinkedHashMap<>();
    for (SagaDefinition.Step step : definition.steps()) {
      byName.put(step.name(), step);
    }
    List<SagaStepRecord> steps = new ArrayList<>(
        store.findSteps(connection, current.tenantId(), current.id()));
    steps.sort((left, right) -> Integer.compare(right.stepSeq(), left.stepSeq()));
    for (SagaStepRecord step : steps) {
      if (step.status() != SagaStepStatus.SUCCEEDED) {
        continue;
      }
      if (claimToken != null && !store.holdsClaim(connection, current.tenantId(), current.id(), claimToken)) {
        return reloadLatest(connection, current);
      }
      SagaDefinition.Step stepDefinition = byName.get(step.stepName());
      Instant now = clock.instant();
      try {
        if (stepDefinition != null && stepDefinition.hasCompensation()) {
          stepDefinition.compensation().compensate(new SagaContext(current.tenantId(),
              definition.type(), current.sagaKey(), current.payloadJson(), step.stepName(),
              step.attemptCount()));
        }
        store.saveStep(connection, new SagaStepRecord(step.sagaId(), step.tenantId(),
            step.stepName(), step.stepSeq(), SagaStepStatus.COMPENSATED, step.attemptCount(),
            step.lastError(), now));
      } catch (RuntimeException failure) {
        String reason = "compensation failed for step " + step.stepName() + ": "
            + failure.getClass().getSimpleName();
        return parkForManualIntervention(connection, current, reason, claimToken);
      }
    }
    return commitStatus(connection, current, SagaStatus.COMPENSATED, current.attemptCount(), null,
        null, claimToken);
  }

  private SagaStepResult invoke(SagaDefinition.Step step, SagaInstance saga, int attempt) {
    try {
      return step.action().apply(new SagaContext(saga.tenantId(), saga.sagaType(), saga.sagaKey(),
          saga.payloadJson(), step.name(), attempt));
    } catch (RuntimeException failure) {
      String detail = failure.getClass().getSimpleName()
          + (failure.getMessage() == null ? "" : ": " + failure.getMessage());
      return SagaStepResult.retryableFailure(detail);
    }
  }

  private SagaInstance scheduleRetry(Connection connection, SagaInstance saga, int attempt,
      String error, Instant now, String claimToken) throws SQLException {
    Instant nextRetryAt = now.plusSeconds(retryPolicy.delaySeconds(attempt));
    return commitStatus(connection, saga, SagaStatus.RETRY_WAIT, attempt, error, nextRetryAt,
        claimToken);
  }

  private SagaInstance parkForManualIntervention(Connection connection, SagaInstance saga,
      String reason, String claimToken) throws SQLException {
    Instant now = clock.instant();
    int updated = store.transitionFenced(connection, saga.tenantId(), saga.id(), saga.status(),
        SagaStatus.MANUAL_INTERVENTION, saga.attemptCount(), reason, null, claimToken, now);
    SagaInstance parked = reloadLatest(connection, saga);
    if (updated == 1 && parked.status() == SagaStatus.MANUAL_INTERVENTION) {
      alertSink.onManualIntervention(parked, reason);
    }
    return parked;
  }

  /**
   * Applies a fenced status CAS and reloads. A lost CAS means another worker advanced the saga first,
   * so the fresh row is returned instead of overwriting the winner.
   */
  private SagaInstance commitStatus(Connection connection, SagaInstance saga, SagaStatus next,
      int attempt, String error, Instant nextRetryAt, String claimToken) throws SQLException {
    Instant now = clock.instant();
    store.transitionFenced(connection, saga.tenantId(), saga.id(), saga.status(), next,
        attempt, error, nextRetryAt, claimToken, now);
    return reloadLatest(connection, saga);
  }

  private SagaInstance reloadLatest(Connection connection, SagaInstance saga) throws SQLException {
    return store.findByKey(connection, saga.tenantId(), saga.sagaType(), saga.sagaKey())
        .orElseThrow(() -> new IllegalStateException(
            "saga row vanished: " + saga.sagaType() + "/" + saga.sagaKey()));
  }

  private Map<String, SagaStepRecord> stepsByName(Connection connection, SagaInstance saga)
      throws SQLException {
    Map<String, SagaStepRecord> byName = new LinkedHashMap<>();
    for (SagaStepRecord record : store.findSteps(connection, saga.tenantId(), saga.id())) {
      byName.put(record.stepName(), record);
    }
    return byName;
  }

  private static SagaStepRecord stepRecord(SagaInstance saga, SagaDefinition.Step step,
      SagaStepStatus status, int attempt, String error, Instant now) {
    return new SagaStepRecord(saga.id(), saga.tenantId(), step.name(), step.seq(), status, attempt,
        error, now);
  }
}
