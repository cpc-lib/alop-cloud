package cc.ivera.alop.ownersettlement.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.ownersettlement.application.saga.StatementPayableSagaCoordinator;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.time.Clock;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Wires durable Saga execution, alerting, and scheduled recovery reconciliation for
 * {@code alop-owner-settlement} statement payable sagas.
 */
@Configuration(proxyBeanMethods = false)
public class OwnerSettlementSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(OwnerSettlementSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore ownerSettlementSagaStore(@Value("${alop.owner-settlement.worker-id:31}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink ownerSettlementSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-owner-settlement tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-owner-settlement",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor ownerSettlementSagaExecutor(
      SagaStore ownerSettlementSagaStore,
      SagaAlertSink ownerSettlementSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        ownerSettlementSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        ownerSettlementSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  SagaRecoveryJob ownerSettlementSagaRecoveryJob(
      SagaStore ownerSettlementSagaStore,
      DurableSagaExecutor ownerSettlementSagaExecutor,
      ObjectProvider<StatementPayableSagaCoordinator> coordinatorProvider,
      SagaAlertSink ownerSettlementSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    StatementPayableSagaCoordinator coordinator = coordinatorProvider.getIfAvailable();
    SagaDefinition def = coordinator != null
        ? coordinator.recoveryDefinition()
        : SagaDefinition.of(
            StatementPayableSagaCoordinator.SAGA_TYPE,
            new SagaDefinition.Step(
                StatementPayableSagaCoordinator.STEP_APPROVE_STATEMENT, 1,
                ctx -> SagaStepResult.unknown("Owner settlement saga coordinator unavailable"), null));
    return new SagaRecoveryJob(
        ownerSettlementSagaStore,
        ownerSettlementSagaExecutor,
        SagaRecoveryJob.registry(def),
        ownerSettlementSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class OwnerSettlementSagaRecoverySchedulerConfiguration {

    @Bean
    OwnerSettlementSagaRecoveryScheduler ownerSettlementSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob ownerSettlementSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new OwnerSettlementSagaRecoveryScheduler(
          dataSource, ownerSettlementSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class OwnerSettlementSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(OwnerSettlementSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    OwnerSettlementSagaRecoveryScheduler(
        DataSource dataSource, SagaRecoveryJob recoveryJob, int batchSize, MeterRegistry meterRegistry) {
      this.dataSource = dataSource;
      this.recoveryJob = recoveryJob;
      this.batchSize = batchSize;
      this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${alop.saga.recovery.poll-delay-ms:30000}")
    void run() {
      try (Connection connection = dataSource.getConnection()) {
        SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(connection, batchSize);
        if (meterRegistry != null) {
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-owner-settlement")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-owner-settlement")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-owner-settlement")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-owner-settlement")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "OwnerSettlement saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("OwnerSettlement saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
