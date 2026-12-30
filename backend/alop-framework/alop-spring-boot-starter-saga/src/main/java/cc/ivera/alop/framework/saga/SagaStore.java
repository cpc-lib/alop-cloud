package cc.ivera.alop.framework.saga;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for durable sagas. Every method requires a caller-owned connection and never
 * commits: the caller decides the transaction boundary.
 *
 * <p>All mutating calls use status-based compare-and-set with an incremented {@code version}, so two
 * workers can never apply conflicting transitions and no pessimistic lock is required.
 */
public interface SagaStore {

  /** Inserts the saga header when absent and returns the durable row either way. */
  SagaInstance createIfAbsent(
      Connection connection, long tenantId, String sagaType, String sagaKey, String payloadJson,
      Instant now) throws SQLException;

  /**
   * Atomically creates a new leased saga row (if absent) or claims an existing non-terminal row whose
   * lease is free/expired. Returns {@link Optional#empty()} when another worker currently holds a live
   * unexpired lease on the saga so callers must not drive it concurrently.
   */
  default Optional<SagaInstance> createOrClaimForDrive(
      Connection connection, long tenantId, String sagaType, String sagaKey, String payloadJson,
      String claimToken, Instant now, Instant leaseUntil) throws SQLException {
    return Optional.of(createIfAbsent(connection, tenantId, sagaType, sagaKey, payloadJson, now));
  }

  /**
   * Claims an existing saga row for direct compensation (including {@code COMPLETED} sagas when
   * explicitly compensated). Returns {@link Optional#empty()} if held by another live lease or already
   * terminal ({@code COMPENSATED}/{@code MANUAL_INTERVENTION}).
   */
  default Optional<SagaInstance> claimForCompensation(
      Connection connection, long tenantId, long id, String claimToken, Instant now,
      Instant leaseUntil) throws SQLException {
    return Optional.empty();
  }

  /** Returns true if the caller still owns the active fencing lease token on this saga row. */
  default boolean holdsClaim(
      Connection connection, long tenantId, long id, String claimToken) throws SQLException {
    return true;
  }

  Optional<SagaInstance> findByKey(
      Connection connection, long tenantId, String sagaType, String sagaKey) throws SQLException;

  /**
   * Claims up to {@code limit} auto-drivable sagas whose retry time has arrived and whose lease is
   * free or expired. Claiming is a lease CAS, so a crashed worker is recovered after the lease.
   */
  List<SagaInstance> claimDue(
      Connection connection, String claimToken, Instant now, Instant leaseUntil, int limit)
      throws SQLException;

  int releaseClaim(Connection connection, long tenantId, long id, String claimToken)
      throws SQLException;

  List<SagaStepRecord> findSteps(Connection connection, long tenantId, long sagaId)
      throws SQLException;

  /** Updates the step row when present, otherwise inserts it. */
  void saveStep(Connection connection, SagaStepRecord step) throws SQLException;

  int transition(
      Connection connection, long tenantId, long id, SagaStatus expected, SagaStatus next,
      int attemptCount, String lastError, Instant nextRetryAt, Instant now) throws SQLException;

  /** Fenced transition that only succeeds when the caller still owns {@code claimToken}. */
  default int transitionFenced(
      Connection connection, long tenantId, long id, SagaStatus expected, SagaStatus next,
      int attemptCount, String lastError, Instant nextRetryAt, String claimToken, Instant now)
      throws SQLException {
    return transition(connection, tenantId, id, expected, next, attemptCount, lastError,
        nextRetryAt, now);
  }

  /** Updates the durable saga payload so downstream steps and compensations observe outputs. */
  default int updatePayload(
      Connection connection, long tenantId, long id, String payloadJson, Instant now)
      throws SQLException {
    return 0;
  }

  /** Fenced payload update that only succeeds when the caller still owns {@code claimToken}. */
  default int updatePayloadFenced(
      Connection connection, long tenantId, long id, String payloadJson, String claimToken,
      Instant now) throws SQLException {
    return updatePayload(connection, tenantId, id, payloadJson, now);
  }
}
