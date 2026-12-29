package cc.ivera.alop.organization.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.organization.application.saga.MembershipOffboardingTransferSaga;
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
 * {@code alop-organization} membership offboarding transfer sagas.
 */
@Configuration(proxyBeanMethods = false)
public class OrganizationSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(OrganizationSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore organizationSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink organizationSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-organization tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-organization",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor organizationSagaExecutor(
      SagaStore organizationSagaStore,
      SagaAlertSink organizationSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        organizationSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        organizationSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  SagaRecoveryJob organizationSagaRecoveryJob(
      SagaStore organizationSagaStore,
      DurableSagaExecutor organizationSagaExecutor,
      ObjectProvider<MembershipOffboardingTransferSaga> offboardingSagaProvider,
      SagaAlertSink organizationSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    MembershipOffboardingTransferSaga saga = offboardingSagaProvider.getIfAvailable();
    SagaDefinition def = saga != null
        ? saga.recoveryDefinition()
        : SagaDefinition.of(
            MembershipOffboardingTransferSaga.SAGA_TYPE,
            new SagaDefinition.Step(
                MembershipOffboardingTransferSaga.STEP_TRANSFER_OWNERSHIP, 1,
                ctx -> SagaStepResult.unknown("Organization offboarding saga handler unavailable"), null));
    return new SagaRecoveryJob(
        organizationSagaStore,
        organizationSagaExecutor,
        SagaRecoveryJob.registry(def),
        organizationSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class OrganizationSagaRecoverySchedulerConfiguration {

    @Bean
    OrganizationSagaRecoveryScheduler organizationSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob organizationSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new OrganizationSagaRecoveryScheduler(
          dataSource, organizationSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class OrganizationSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(OrganizationSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    OrganizationSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-organization")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-organization")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-organization")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-organization")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Organization saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Organization saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
