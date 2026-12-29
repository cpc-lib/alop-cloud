package cc.ivera.alop.framework.saga;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * MyBatis-Plus + XML implementation of {@link SagaStore} over {@code saga_instance} / {@code saga_step}.
 *
 * <p>Required schema (per service Flyway migration):
 * <pre>
 * saga_instance(id, tenant_id, saga_type, saga_key, status, payload, attempt_count, last_error,
 *               next_retry_at, claim_token, lease_until, version, created_at, updated_at)
 *   PRIMARY KEY (id), UNIQUE KEY uk_saga_instance (tenant_id, saga_type, saga_key)
 * saga_step(id, tenant_id, saga_id, step_name, step_seq, status, attempt_count, last_error, executed_at)
 *   PRIMARY KEY (id), UNIQUE KEY uk_saga_step (tenant_id, saga_id, step_name)
 * </pre>
 */
public final class JdbcSagaStore implements SagaStore {

  private static final int MAX_ERROR_LENGTH = 512;

  private final LongSupplier idGenerator;
  private final Clock clock;

  public JdbcSagaStore(LongSupplier idGenerator) {
    this(idGenerator, Clock.systemUTC());
  }

  public JdbcSagaStore(LongSupplier idGenerator, Clock clock) {
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public SagaInstance createIfAbsent(
      Connection connection, long tenantId, String sagaType, String sagaKey, String payloadJson,
      Instant now) throws SQLException {
    Optional<SagaInstance> existing = findByKey(connection, tenantId, sagaType, sagaKey);
    if (existing.isPresent()) {
      return existing.get();
    }
    try {
      SagaMapperSupport.onConnection(connection, mapper -> {
        mapper.insertInstance(idGenerator.getAsLong(), tenantId, sagaType, sagaKey,
            SagaStatus.RUNNING.name(), payloadJson, Timestamp.from(now));
        return null;
      });
    } catch (SQLException insertFailure) {
      // Concurrent creation of the same business key: the unique index wins, reuse that row.
      Optional<SagaInstance> raced = findByKey(connection, tenantId, sagaType, sagaKey);
      if (raced.isPresent()) {
        return raced.get();
      }
      throw insertFailure;
    }
    return findByKey(connection, tenantId, sagaType, sagaKey)
        .orElseThrow(() -> new IllegalStateException(
            "saga row vanished after insert: " + sagaType + "/" + sagaKey));
  }

  @Override
  public Optional<SagaInstance> findByKey(
      Connection connection, long tenantId, String sagaType, String sagaKey) throws SQLException {
    SagaInstanceRow row = SagaMapperSupport.onConnection(connection,
        mapper -> mapper.selectByKey(tenantId, sagaType, sagaKey));
    return Optional.ofNullable(row).map(JdbcSagaStore::toInstance);
  }

  @Override
  public List<SagaInstance> claimDue(
      Connection connection, String claimToken, Instant now, Instant leaseUntil, int limit)
      throws SQLException {
    Objects.requireNonNull(claimToken, "claimToken must not be null");
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be positive");
    }
    List<SagaInstanceRow> candidates = SagaMapperSupport.onConnection(connection,
        mapper -> mapper.selectDue(Timestamp.from(now), limit));
    List<SagaInstance> claimed = new ArrayList<>(candidates.size());
    for (SagaInstanceRow row : candidates) {
      int updated = SagaMapperSupport.onConnection(connection, mapper -> mapper.claimById(
          row.getId(), row.getTenantId(), claimToken, Timestamp.from(leaseUntil),
          Timestamp.from(now)));
      if (updated == 1) {
        claimed.add(toInstance(row));
      }
    }
    return claimed;
  }

  @Override
  public int releaseClaim(Connection connection, long tenantId, long id, String claimToken)
      throws SQLException {
    return SagaMapperSupport.onConnection(connection,
        mapper -> mapper.releaseClaim(tenantId, id, claimToken));
  }

  @Override
  public List<SagaStepRecord> findSteps(Connection connection, long tenantId, long sagaId)
      throws SQLException {
    List<SagaStepRow> rows = SagaMapperSupport.onConnection(connection,
        mapper -> mapper.selectSteps(tenantId, sagaId));
    List<SagaStepRecord> steps = new ArrayList<>(rows.size());
    for (SagaStepRow row : rows) {
      steps.add(new SagaStepRecord(row.getSagaId(), row.getTenantId(), row.getStepName(),
          row.getStepSeq(), SagaStepStatus.valueOf(row.getStatus()), row.getAttemptCount(),
          row.getLastError(), toInstant(row.getExecutedAt())));
    }
    return steps;
  }

  @Override
  public void saveStep(Connection connection, SagaStepRecord step) throws SQLException {
    Objects.requireNonNull(step, "step must not be null");
    Timestamp executedAt = step.executedAt() == null ? null : Timestamp.from(step.executedAt());
    String truncatedError = truncateError(step.lastError());
    int updated = SagaMapperSupport.onConnection(connection, mapper -> mapper.updateStep(
        step.tenantId(), step.sagaId(), step.stepName(), step.status().name(),
        step.attemptCount(), truncatedError, executedAt));
    if (updated == 0) {
      SagaMapperSupport.onConnection(connection, mapper -> mapper.insertStep(
          idGenerator.getAsLong(), step.tenantId(), step.sagaId(), step.stepName(),
          step.stepSeq(), step.status().name(), step.attemptCount(), truncatedError,
          executedAt));
    }
  }

  @Override
  public int transition(
      Connection connection, long tenantId, long id, SagaStatus expected, SagaStatus next,
      int attemptCount, String lastError, Instant nextRetryAt, Instant now) throws SQLException {
    Objects.requireNonNull(expected, "expected status must not be null");
    Objects.requireNonNull(next, "next status must not be null");
    Timestamp retryAt = nextRetryAt == null ? null : Timestamp.from(nextRetryAt);
    String truncatedError = truncateError(lastError);
    return SagaMapperSupport.onConnection(connection, mapper -> mapper.transition(
        tenantId, id, expected.name(), next.name(), attemptCount, truncatedError, retryAt,
        Timestamp.from(now)));
  }

  @Override
  public int updatePayload(
      Connection connection, long tenantId, long id, String payloadJson, Instant now)
      throws SQLException {
    Objects.requireNonNull(now, "now must not be null");
    return SagaMapperSupport.onConnection(connection, mapper -> mapper.updatePayload(
        tenantId, id, payloadJson, Timestamp.from(now)));
  }

  public Instant now() {
    return clock.instant();
  }

  private static SagaInstance toInstance(SagaInstanceRow row) {
    return new SagaInstance(row.getId(), row.getTenantId(), row.getSagaType(), row.getSagaKey(),
        SagaStatus.valueOf(row.getStatus()), row.getPayload(), row.getAttemptCount(),
        row.getLastError(), toInstant(row.getNextRetryAt()), toInstant(row.getCreatedAt()),
        toInstant(row.getUpdatedAt()));
  }

  private static Instant toInstant(Timestamp timestamp) {
    return timestamp == null ? null : timestamp.toInstant();
  }

  private static String truncateError(String error) {
    if (error == null || error.length() <= MAX_ERROR_LENGTH) {
      return error;
    }
    return error.substring(0, MAX_ERROR_LENGTH - 3) + "...";
  }
}
