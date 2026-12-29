package cc.ivera.alop.workflow.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.workflow.application.saga.WorkflowApprovalSaga;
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
 * {@code alop-workflow} approval lifecycle sagas.
 */
@Configuration(proxyBeanMethods = false)
public class WorkflowSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(WorkflowSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore workflowSagaStore(SnowflakeIdGenerator workflowIdGenerator) {
    return new JdbcSagaStore(workflowIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink workflowSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-workflow tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-workflow",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor workflowSagaExecutor(
      SagaStore workflowSagaStore,
      SagaAlertSink workflowSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        workflowSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        workflowSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  SagaRecoveryJob workflowSagaRecoveryJob(
      SagaStore workflowSagaStore,
      DurableSagaExecutor workflowSagaExecutor,
      ObjectProvider<WorkflowApprovalSaga> workflowApprovalSagaProvider,
      SagaAlertSink workflowSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    WorkflowApprovalSaga saga = workflowApprovalSagaProvider.getIfAvailable();
    SagaDefinition[] defs = saga != null
        ? saga.recoveryDefinitions().toArray(SagaDefinition[]::new)
        : new SagaDefinition[] {
            SagaDefinition.of(
                WorkflowApprovalSaga.SAGA_TYPE_START,
                new SagaDefinition.Step(
                    WorkflowApprovalSaga.STEP_PERSIST_START, 1,
                    ctx -> SagaStepResult.unknown("WorkflowApprovalSaga bean unavailable"), null)),
            SagaDefinition.of(
                WorkflowApprovalSaga.SAGA_TYPE_COMPLETE,
                new SagaDefinition.Step(
                    WorkflowApprovalSaga.STEP_PERSIST_COMPLETE, 1,
                    ctx -> SagaStepResult.unknown("WorkflowApprovalSaga bean unavailable"), null)),
            SagaDefinition.of(
                WorkflowApprovalSaga.SAGA_TYPE_CANCEL,
                new SagaDefinition.Step(
                    WorkflowApprovalSaga.STEP_PERSIST_CANCEL, 1,
                    ctx -> SagaStepResult.unknown("WorkflowApprovalSaga bean unavailable"), null))
        };
    return new SagaRecoveryJob(
        workflowSagaStore,
        workflowSagaExecutor,
        SagaRecoveryJob.registry(defs),
        workflowSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class WorkflowSagaRecoverySchedulerConfiguration {

    @Bean
    WorkflowSagaRecoveryScheduler workflowSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob workflowSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new WorkflowSagaRecoveryScheduler(
          dataSource, workflowSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class WorkflowSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(WorkflowSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    WorkflowSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-workflow")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-workflow")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-workflow")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-workflow")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Workflow saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Workflow saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
