package cc.ivera.alop.infra.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.infra.application.saga.IntegrationRecoverySaga;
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
 * {@code alop-infra} integration task recovery sagas.
 */
@Configuration(proxyBeanMethods = false)
public class InfraSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(InfraSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore infraSagaStore(SnowflakeIdGenerator infraIdGenerator) {
    return new JdbcSagaStore(infraIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink infraSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-infra tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-infra",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor infraSagaExecutor(
      SagaStore infraSagaStore,
      SagaAlertSink infraSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        infraSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        infraSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  SagaRecoveryJob infraSagaRecoveryJob(
      SagaStore infraSagaStore,
      DurableSagaExecutor infraSagaExecutor,
      ObjectProvider<IntegrationRecoverySaga> recoverySagaProvider,
      SagaAlertSink infraSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    IntegrationRecoverySaga saga = recoverySagaProvider.getIfAvailable();
    SagaDefinition[] defs = saga != null
        ? saga.recoveryDefinitions().toArray(SagaDefinition[]::new)
        : new SagaDefinition[] {
            stub(IntegrationRecoverySaga.SAGA_TYPE_CREATE),
            stub(IntegrationRecoverySaga.SAGA_TYPE_RETRY),
            stub(IntegrationRecoverySaga.SAGA_TYPE_RESOLVE),
            stub(IntegrationRecoverySaga.SAGA_TYPE_ESCALATE)
        };
    return new SagaRecoveryJob(
        infraSagaStore,
        infraSagaExecutor,
        SagaRecoveryJob.registry(defs),
        infraSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  private static SagaDefinition stub(String sagaType) {
    return SagaDefinition.of(
        sagaType,
        new SagaDefinition.Step(
            IntegrationRecoverySaga.STEP_PERSIST_TASK, 1,
            ctx -> SagaStepResult.unknown("Infra IntegrationRecoverySaga bean unavailable"), null));
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class InfraSagaRecoverySchedulerConfiguration {

    @Bean
    InfraSagaRecoveryScheduler infraSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob infraSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new InfraSagaRecoveryScheduler(
          dataSource, infraSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class InfraSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(InfraSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    InfraSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-infra")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-infra")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-infra")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-infra")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Infra saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Infra saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
