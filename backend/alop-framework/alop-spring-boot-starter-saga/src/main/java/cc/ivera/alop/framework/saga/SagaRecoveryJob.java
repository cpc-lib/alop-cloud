package cc.ivera.alop.framework.saga;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Reconciliation entry point for durable sagas.
 *
 * <p>Claims sagas whose retry time arrived or whose worker lease expired, then re-drives them through
 * their registered definition. Sagas without a registered definition and sagas that end in
 * {@link SagaStatus#MANUAL_INTERVENTION} are reported through {@link SagaAlertSink} instead of being
 * retried blindly.
 */
public final class SagaRecoveryJob {

  /** Result of one reconciliation pass. */
  public record Outcome(int claimed, int driven, int parked, int skipped, int leaseExpired) {
  }

  private final SagaStore store;
  private final DurableSagaExecutor executor;
  private final Map<String, SagaDefinition> definitions;
  private final SagaAlertSink alertSink;
  private final Clock clock;
  private final int leaseSeconds;

  public SagaRecoveryJob(SagaStore store, DurableSagaExecutor executor,
      Map<String, SagaDefinition> definitions, SagaAlertSink alertSink, Clock clock,
      int leaseSeconds) {
    this.store = Objects.requireNonNull(store, "store must not be null");
    this.executor = Objects.requireNonNull(executor, "executor must not be null");
    this.definitions = Map.copyOf(Objects.requireNonNull(definitions, "definitions must not be null"));
    this.alertSink = Objects.requireNonNull(alertSink, "alertSink must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    if (leaseSeconds <= 0) {
      throw new IllegalArgumentException("leaseSeconds must be positive");
    }
    this.leaseSeconds = leaseSeconds;
  }

  /** Registers saga definitions by type. */
  public static Map<String, SagaDefinition> registry(SagaDefinition... sagaDefinitions) {
    Map<String, SagaDefinition> byType = new LinkedHashMap<>();
    for (SagaDefinition definition : sagaDefinitions) {
      SagaDefinition previous = byType.put(definition.type(), definition);
      if (previous != null) {
        throw new IllegalArgumentException("duplicate saga definition: " + definition.type());
      }
    }
    return byType;
  }

  public Outcome runOnce(Connection connection, int limit) throws SQLException {
    if (limit <= 0) {
      throw new IllegalArgumentException("limit must be positive");
    }
    Instant now = clock.instant();
    String claimToken = "saga-recovery-" + UUID.randomUUID();
    List<SagaInstance> claimed =
        store.claimDue(connection, claimToken, now, now.plusSeconds(leaseSeconds), limit);
    int driven = 0;
    int parked = 0;
    int skipped = 0;
    int leaseExpired = 0;
    for (SagaInstance saga : claimed) {
      if (saga.status() == SagaStatus.RUNNING || saga.status() == SagaStatus.COMPENSATING) {
        // RUNNING/COMPENSATING was only claimable because its previous lease ran out: the owner died mid-step.
        leaseExpired++;
      }
      SagaDefinition definition = definitions.get(saga.sagaType());
      if (definition == null) {
        store.releaseClaim(connection, saga.tenantId(), saga.id(), claimToken);
        alertSink.onManualIntervention(saga,
            "no saga definition registered for type " + saga.sagaType());
        skipped++;
        continue;
      }
      SagaInstance result = executor.drive(connection, definition, saga, claimToken);
      driven++;
      if (result.status() == SagaStatus.MANUAL_INTERVENTION) {
        parked++;
      }
    }
    return new Outcome(claimed.size(), driven, parked, skipped, leaseExpired);
  }
}
