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

  /** Updates the durable saga payload so downstream steps and compensations observe outputs. */
  default int updatePayload(
      Connection connection, long tenantId, long id, String payloadJson, Instant now)
      throws SQLException {
    return 0;
  }
}
