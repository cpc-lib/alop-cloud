package cc.ivera.alop.tenant.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.tenant.application.port.TenantTerminationReadinessPort;
import cc.ivera.alop.tenant.application.saga.TenantMigrationSaga;
import cc.ivera.alop.tenant.application.saga.TenantProvisioningSaga;
import cc.ivera.alop.tenant.application.saga.TenantRetentionSaga;
import cc.ivera.alop.tenant.domain.service.TenantRouteChangeService;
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
 * {@code alop-tenant} provisioning, route migration, and retention sagas.
 */
@Configuration(proxyBeanMethods = false)
public class TenantSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(TenantSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(TenantRouteChangeService.class)
  TenantRouteChangeService tenantRouteChangeService() {
    return new TenantRouteChangeService();
  }

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore tenantSagaStore(
      ObjectProvider<SnowflakeIdGenerator> idGeneratorProvider,
      @Value("${alop.tenant.worker-id:2}") long workerId) {
    SnowflakeIdGenerator generator = idGeneratorProvider.getIfAvailable(
        () -> new SnowflakeIdGenerator(workerId));
    return new JdbcSagaStore(generator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink tenantSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-tenant tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-tenant",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor tenantSagaExecutor(
      SagaStore tenantSagaStore,
      SagaAlertSink tenantSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        tenantSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        tenantSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  TenantMigrationSaga tenantMigrationSaga(
      TenantRouteChangeService routeChangeService,
      DataSource dataSource,
      SagaStore tenantSagaStore,
      DurableSagaExecutor tenantSagaExecutor) {
    return new TenantMigrationSaga(routeChangeService, dataSource, tenantSagaStore, tenantSagaExecutor);
  }

  @Bean
  TenantRetentionSaga tenantRetentionSaga(
      DataSource dataSource,
      SagaStore tenantSagaStore,
      DurableSagaExecutor tenantSagaExecutor) {
    return new TenantRetentionSaga(dataSource, tenantSagaStore, tenantSagaExecutor);
  }

  @Bean
  SagaRecoveryJob tenantSagaRecoveryJob(
      SagaStore tenantSagaStore,
      DurableSagaExecutor tenantSagaExecutor,
      TenantMigrationSaga tenantMigrationSaga,
      TenantRetentionSaga tenantRetentionSaga,
      ObjectProvider<TenantTerminationReadinessPort> readinessPortProvider,
      SagaAlertSink tenantSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    TenantTerminationReadinessPort readinessPort = readinessPortProvider.getIfAvailable();
    return new SagaRecoveryJob(
        tenantSagaStore,
        tenantSagaExecutor,
        SagaRecoveryJob.registry(
            TenantProvisioningSaga.recoveryDefinition(
                (step, ctx) -> SagaStepResult.unknown(
                    "Tenant provisioning interrupted at step " + step + "; manual verification required"),
                null),
            tenantMigrationSaga.recoveryDefinition(),
            tenantRetentionSaga.recoveryDefinition(
                ctx -> {
                  if (readinessPort == null) {
                    return SagaStepResult.unknown("TenantTerminationReadinessPort is not configured");
                  }
                  return readinessPort.check(ctx.tenantId()).isReady()
                      ? SagaStepResult.completed()
                      : SagaStepResult.retryableFailure("IN_FLIGHT_SETTLEMENT_PENDING");
                },
                ctx -> SagaStepResult.completed())),
        tenantSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class TenantSagaRecoverySchedulerConfiguration {

    @Bean
    TenantSagaRecoveryScheduler tenantSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob tenantSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new TenantSagaRecoveryScheduler(
          dataSource, tenantSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class TenantSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(TenantSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    TenantSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-tenant")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-tenant")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-tenant")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-tenant")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Tenant saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Tenant saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
