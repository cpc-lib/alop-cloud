package cc.ivera.alop.operations.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.operations.application.command.OperationsEventPublisher;
import cc.ivera.alop.operations.application.saga.RenovationConflictSagaCoordinator;
import cc.ivera.alop.operations.application.saga.ScheduleBlockPort;
import cc.ivera.alop.operations.infrastructure.persistence.repository.MybatisOperationsRepository;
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
 * {@code alop-operations} renovation schedule conflict sagas.
 */
@Configuration(proxyBeanMethods = false)
public class OperationsSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(OperationsSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore operationsSagaStore(SnowflakeIdGenerator operationsIdGenerator) {
    return new JdbcSagaStore(operationsIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink operationsSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-operations tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-operations",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor operationsSagaExecutor(
      SagaStore operationsSagaStore,
      SagaAlertSink operationsSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        operationsSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        operationsSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(ScheduleBlockPort.class)
  ScheduleBlockPort failClosedScheduleBlockPort() {
    return new ScheduleBlockPort() {
      @Override
      public Outcome block(long tenantId, long resourceUnitId, long sourceId, String sourceType) {
        return Outcome.UNKNOWN;
      }

      @Override
      public Outcome release(long tenantId, long resourceUnitId, long sourceId) {
        return Outcome.UNKNOWN;
      }
    };
  }

  @Bean
  RenovationConflictSagaCoordinator renovationConflictSagaCoordinator(
      MybatisOperationsRepository operationsRepository,
      ScheduleBlockPort scheduleBlockPort,
      OperationsEventPublisher operationsEventPublisher,
      DataSource dataSource,
      SagaStore operationsSagaStore,
      DurableSagaExecutor operationsSagaExecutor) {
    return new RenovationConflictSagaCoordinator(
        operationsRepository,
        operationsRepository,
        scheduleBlockPort,
        operationsEventPublisher,
        Clock.systemUTC(),
        dataSource,
        operationsSagaStore,
        operationsSagaExecutor);
  }

  @Bean
  SagaRecoveryJob operationsSagaRecoveryJob(
      SagaStore operationsSagaStore,
      DurableSagaExecutor operationsSagaExecutor,
      RenovationConflictSagaCoordinator renovationConflictSagaCoordinator,
      SagaAlertSink operationsSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    SagaDefinition[] defs = renovationConflictSagaCoordinator.recoveryDefinitions()
        .toArray(SagaDefinition[]::new);
    return new SagaRecoveryJob(
        operationsSagaStore,
        operationsSagaExecutor,
        SagaRecoveryJob.registry(defs),
        operationsSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class OperationsSagaRecoverySchedulerConfiguration {

    @Bean
    OperationsSagaRecoveryScheduler operationsSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob operationsSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new OperationsSagaRecoveryScheduler(
          dataSource, operationsSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class OperationsSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(OperationsSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    OperationsSagaRecoveryScheduler(
        DataSource dataSource, SagaRecoveryJob recoveryJob, int batchSize, MeterRegistry meterRegistry) {
      this.dataSource = dataSource;
      this.recoveryJob = recoveryJob;
      this.batchSize = batchSize;
      this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${alop.saga.recovery.interval-ms:30000}")
    void run() {
      try (Connection connection = dataSource.getConnection()) {
        SagaRecoveryJob.Outcome outcome = recoveryJob.runOnce(connection, batchSize);
        if (meterRegistry != null) {
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-operations")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-operations")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-operations")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-operations")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Operations saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Operations saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
