package cc.ivera.alop.ap.infrastructure.config;

import cc.ivera.alop.ap.application.saga.OwnerSettlementPayableSagaCoordinator;
import cc.ivera.alop.ap.application.saga.PayoutExecutionSagaCoordinator;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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
 * {@code alop-ap} payout execution and owner settlement payable sagas.
 */
@Configuration(proxyBeanMethods = false)
public class ApSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(ApSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore apSagaStore(@Value("${alop.ap.worker-id:15}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink apSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-ap tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-ap",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor apSagaExecutor(
      SagaStore apSagaStore,
      SagaAlertSink apSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        apSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        apSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  SagaRecoveryJob apSagaRecoveryJob(
      SagaStore apSagaStore,
      DurableSagaExecutor apSagaExecutor,
      ObjectProvider<PayoutExecutionSagaCoordinator> payoutCoordinatorProvider,
      ObjectProvider<OwnerSettlementPayableSagaCoordinator> ownerPayableCoordinatorProvider,
      SagaAlertSink apSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    List<SagaDefinition> defs = new ArrayList<>();
    PayoutExecutionSagaCoordinator payoutCoord = payoutCoordinatorProvider.getIfAvailable();
    defs.add(payoutCoord != null
        ? payoutCoord.recoveryDefinition()
        : SagaDefinition.of(
            PayoutExecutionSagaCoordinator.SAGA_TYPE,
            new SagaDefinition.Step(
                PayoutExecutionSagaCoordinator.STEP_BEGIN_PROCESSING, 1,
                ctx -> SagaStepResult.unknown("AP payout coordinator unavailable for recovery"), null)));
    OwnerSettlementPayableSagaCoordinator ownerCoord = ownerPayableCoordinatorProvider.getIfAvailable();
    defs.add(ownerCoord != null
        ? ownerCoord.recoveryDefinition()
        : SagaDefinition.of(
            OwnerSettlementPayableSagaCoordinator.SAGA_TYPE,
            new SagaDefinition.Step(
                OwnerSettlementPayableSagaCoordinator.STEP_CREATE_PAYABLE, 1,
                ctx -> SagaStepResult.unknown("AP owner settlement coordinator unavailable"), null)));
    return new SagaRecoveryJob(
        apSagaStore,
        apSagaExecutor,
        SagaRecoveryJob.registry(defs.toArray(SagaDefinition[]::new)),
        apSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class ApSagaRecoverySchedulerConfiguration {

    @Bean
    ApSagaRecoveryScheduler apSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob apSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new ApSagaRecoveryScheduler(
          dataSource, apSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class ApSagaRecoveryScheduler {
    private static final Logger schedulerLog = LoggerFactory.getLogger(ApSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    ApSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-ap")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-ap")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-ap")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-ap")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "AP saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("AP saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
