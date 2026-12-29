package cc.ivera.alop.file.infrastructure.config;

import cc.ivera.alop.file.application.saga.FileUploadSagaCoordinator;
import cc.ivera.alop.file.application.service.FileStorageService;
import cc.ivera.alop.file.application.service.ObjectStoragePresignPort;
import cc.ivera.alop.file.application.service.VirusScanPort;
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
 * {@code alop-file} upload lifecycle & virus scan sagas.
 */
@Configuration(proxyBeanMethods = false)
public class FileSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(FileSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore fileSagaStore(SnowflakeIdGenerator fileIdGenerator) {
    return new JdbcSagaStore(fileIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink fileSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-file tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-file",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor fileSagaExecutor(
      SagaStore fileSagaStore,
      SagaAlertSink fileSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        fileSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        fileSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  FileUploadSagaCoordinator fileUploadSagaCoordinator(
      FileStorageService fileStorageService,
      ObjectStoragePresignPort objectStoragePresignPort,
      ObjectProvider<VirusScanPort> virusScanPortProvider,
      DataSource dataSource,
      SagaStore fileSagaStore,
      DurableSagaExecutor fileSagaExecutor) {
    VirusScanPort scanPort = virusScanPortProvider.getIfAvailable(VirusScanPort::pendingOnly);
    return new FileUploadSagaCoordinator(
        fileStorageService, objectStoragePresignPort, scanPort, evt -> {},
        Clock.systemUTC(), dataSource, fileSagaStore, fileSagaExecutor);
  }

  @Bean
  SagaRecoveryJob fileSagaRecoveryJob(
      SagaStore fileSagaStore,
      DurableSagaExecutor fileSagaExecutor,
      FileUploadSagaCoordinator fileUploadSagaCoordinator,
      SagaAlertSink fileSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        fileSagaStore,
        fileSagaExecutor,
        SagaRecoveryJob.registry(fileUploadSagaCoordinator.recoveryDefinition()),
        fileSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class FileSagaRecoverySchedulerConfiguration {

    @Bean
    FileSagaRecoveryScheduler fileSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob fileSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new FileSagaRecoveryScheduler(
          dataSource, fileSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class FileSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(FileSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    FileSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-file")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-file")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-file")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-file")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "File saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("File saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
