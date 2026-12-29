package cc.ivera.alop.integration.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.integration.application.saga.IntegrationRecoverySaga;
import cc.ivera.alop.integration.domain.specification.RetryEligibilitySpecification;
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
 * {@code alop-integration} integration task recovery sagas.
 */
@Configuration(proxyBeanMethods = false)
public class IntegrationSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(IntegrationSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore integrationSagaStore(SnowflakeIdGenerator integrationIdGenerator) {
    return new JdbcSagaStore(integrationIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink integrationSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-integration tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-integration",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor integrationSagaExecutor(
      SagaStore integrationSagaStore,
      SagaAlertSink integrationSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        integrationSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        integrationSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  IntegrationRecoverySaga integrationRecoverySaga(
      DataSource dataSource,
      SagaStore integrationSagaStore,
      DurableSagaExecutor integrationSagaExecutor,
      @Value("${alop.integration.recovery.max-retries:3}") int maxRetries) {
    return new IntegrationRecoverySaga(
        new RetryEligibilitySpecification(maxRetries),
        dataSource,
        integrationSagaStore,
        integrationSagaExecutor);
  }

  @Bean
  SagaRecoveryJob integrationSagaRecoveryJob(
      SagaStore integrationSagaStore,
      DurableSagaExecutor integrationSagaExecutor,
      IntegrationRecoverySaga integrationRecoverySaga,
      SagaAlertSink integrationSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        integrationSagaStore,
        integrationSagaExecutor,
        SagaRecoveryJob.registry(integrationRecoverySaga.recoveryDefinition()),
        integrationSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class IntegrationSagaRecoverySchedulerConfiguration {

    @Bean
    IntegrationSagaRecoveryScheduler integrationSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob integrationSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new IntegrationSagaRecoveryScheduler(
          dataSource, integrationSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class IntegrationSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(IntegrationSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    IntegrationSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-integration")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-integration")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-integration")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-integration")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Integration saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Integration saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
