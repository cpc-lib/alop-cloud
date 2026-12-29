package cc.ivera.alop.asset.infrastructure.config;

import cc.ivera.alop.asset.application.saga.ResourceSaleCoordinator;
import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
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
 * {@code alop-asset} resource sale sagas.
 */
@Configuration(proxyBeanMethods = false)
public class AssetSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(AssetSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore assetSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink assetSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-asset tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-asset",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor assetSagaExecutor(
      SagaStore assetSagaStore,
      SagaAlertSink assetSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        assetSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        assetSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  ResourceSaleCoordinator resourceSaleCoordinator(
      AssetHierarchyService assetHierarchyService,
      DataSource dataSource,
      SagaStore assetSagaStore,
      DurableSagaExecutor assetSagaExecutor) {
    return new ResourceSaleCoordinator(
        assetHierarchyService, Clock.systemUTC(), dataSource, assetSagaStore, assetSagaExecutor);
  }

  @Bean
  SagaRecoveryJob assetSagaRecoveryJob(
      SagaStore assetSagaStore,
      DurableSagaExecutor assetSagaExecutor,
      ResourceSaleCoordinator resourceSaleCoordinator,
      SagaAlertSink assetSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        assetSagaStore,
        assetSagaExecutor,
        SagaRecoveryJob.registry(resourceSaleCoordinator.recoveryDefinition()),
        assetSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class AssetSagaRecoverySchedulerConfiguration {

    @Bean
    AssetSagaRecoveryScheduler assetSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob assetSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new AssetSagaRecoveryScheduler(
          dataSource, assetSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class AssetSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(AssetSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    AssetSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-asset")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-asset")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-asset")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-asset")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Asset saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Asset saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
