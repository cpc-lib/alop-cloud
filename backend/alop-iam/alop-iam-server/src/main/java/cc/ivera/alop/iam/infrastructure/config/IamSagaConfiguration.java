package cc.ivera.alop.iam.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.iam.application.saga.IamTenantProvisioningSaga;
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
 * {@code alop-iam} tenant provisioning sagas.
 */
@Configuration(proxyBeanMethods = false)
public class IamSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(IamSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore iamSagaStore(
      ObjectProvider<SnowflakeIdGenerator> iamIdGeneratorProvider,
      @Value("${alop.iam.worker-id:23}") long workerId) {
    SnowflakeIdGenerator ids = iamIdGeneratorProvider.getIfAvailable(() -> new SnowflakeIdGenerator(workerId));
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink iamSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-iam tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-iam",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor iamSagaExecutor(
      SagaStore iamSagaStore,
      SagaAlertSink iamSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        iamSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        iamSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  IamTenantProvisioningSaga iamTenantProvisioningSaga(
      DataSource dataSource,
      SagaStore iamSagaStore,
      DurableSagaExecutor iamSagaExecutor) {
    return new IamTenantProvisioningSaga(dataSource, iamSagaStore, iamSagaExecutor);
  }

  @Bean
  SagaRecoveryJob iamSagaRecoveryJob(
      SagaStore iamSagaStore,
      DurableSagaExecutor iamSagaExecutor,
      SagaAlertSink iamSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        iamSagaStore,
        iamSagaExecutor,
        SagaRecoveryJob.registry(IamTenantProvisioningSaga.recoveryDefinition(null, null)),
        iamSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class IamSagaRecoverySchedulerConfiguration {

    @Bean
    IamSagaRecoveryScheduler iamSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob iamSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new IamSagaRecoveryScheduler(
          dataSource, iamSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class IamSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(IamSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    IamSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob recoveryJob,
        int batchSize,
        MeterRegistry meterRegistry) {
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-iam")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-iam")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-iam")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-iam")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "IAM saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("IAM saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
