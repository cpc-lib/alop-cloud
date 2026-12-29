package cc.ivera.alop.agreement.infrastructure.config;

import cc.ivera.alop.agreement.application.saga.AgreementSignSagaCoordinator;
import cc.ivera.alop.agreement.application.saga.ReservationCommitPort;
import cc.ivera.alop.agreement.application.saga.ResourceTransferSagaCoordinator;
import cc.ivera.alop.agreement.domain.repository.AgreementSignSagaRepository;
import cc.ivera.alop.agreement.domain.repository.ResourceTransferSagaRepository;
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
 * {@code alop-agreement} sign and resource transfer sagas (ADR-006).
 */
@Configuration(proxyBeanMethods = false)
public class AgreementSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(AgreementSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore agreementSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink agreementSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-agreement tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-agreement",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor agreementSagaExecutor(
      SagaStore agreementSagaStore,
      SagaAlertSink agreementSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        agreementSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        agreementSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  AgreementSignSagaCoordinator agreementSignSagaCoordinator(
      AgreementSignSagaRepository repository,
      ReservationCommitPort reservationCommitPort,
      SnowflakeIdGenerator ids,
      DataSource dataSource,
      SagaStore agreementSagaStore,
      DurableSagaExecutor agreementSagaExecutor) {
    return new AgreementSignSagaCoordinator(
        repository, reservationCommitPort, ids::nextId,
        dataSource, agreementSagaStore, agreementSagaExecutor);
  }

  @Bean
  ResourceTransferSagaCoordinator resourceTransferSagaCoordinator(
      ResourceTransferSagaRepository repository,
      SnowflakeIdGenerator ids,
      DataSource dataSource,
      SagaStore agreementSagaStore,
      DurableSagaExecutor agreementSagaExecutor) {
    return new ResourceTransferSagaCoordinator(
        repository, ids::nextId, dataSource, agreementSagaStore, agreementSagaExecutor);
  }

  @Bean
  SagaRecoveryJob agreementSagaRecoveryJob(
      SagaStore agreementSagaStore,
      DurableSagaExecutor agreementSagaExecutor,
      AgreementSignSagaCoordinator signSagaCoordinator,
      ResourceTransferSagaCoordinator transferSagaCoordinator,
      SagaAlertSink agreementSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        agreementSagaStore,
        agreementSagaExecutor,
        SagaRecoveryJob.registry(
            signSagaCoordinator.recoveryDefinition(),
            transferSagaCoordinator.recoveryDefinition(null, null)),
        agreementSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class AgreementSagaRecoverySchedulerConfiguration {

    @Bean
    AgreementSagaRecoveryScheduler agreementSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob agreementSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new AgreementSagaRecoveryScheduler(
          dataSource, agreementSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class AgreementSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(AgreementSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    AgreementSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-agreement")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-agreement")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-agreement")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-agreement")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Agreement saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Agreement saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
