package cc.ivera.alop.crm.infrastructure.config;

import cc.ivera.alop.crm.application.saga.CustomerConversionPort;
import cc.ivera.alop.crm.application.saga.LeadConversionSagaCoordinator;
import cc.ivera.alop.crm.infrastructure.persistence.repository.MybatisCrmRepository;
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
 * {@code alop-crm} lead conversion sagas.
 */
@Configuration(proxyBeanMethods = false)
public class CrmSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(CrmSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore crmSagaStore(SnowflakeIdGenerator crmIdGenerator) {
    return new JdbcSagaStore(crmIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink crmSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-crm tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-crm",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor crmSagaExecutor(
      SagaStore crmSagaStore,
      SagaAlertSink crmSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        crmSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        crmSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(CustomerConversionPort.class)
  CustomerConversionPort failClosedCustomerConversionPort() {
    return lead -> null;
  }

  @Bean
  LeadConversionSagaCoordinator leadConversionSagaCoordinator(
      MybatisCrmRepository crmRepository,
      CustomerConversionPort customerConversionPort,
      DataSource dataSource,
      SagaStore crmSagaStore,
      DurableSagaExecutor crmSagaExecutor) {
    return new LeadConversionSagaCoordinator(
        crmRepository, customerConversionPort, Clock.systemUTC(),
        dataSource, crmSagaStore, crmSagaExecutor);
  }

  @Bean
  SagaRecoveryJob crmSagaRecoveryJob(
      SagaStore crmSagaStore,
      DurableSagaExecutor crmSagaExecutor,
      LeadConversionSagaCoordinator leadConversionSagaCoordinator,
      SagaAlertSink crmSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        crmSagaStore,
        crmSagaExecutor,
        SagaRecoveryJob.registry(leadConversionSagaCoordinator.recoveryDefinition()),
        crmSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class CrmSagaRecoverySchedulerConfiguration {

    @Bean
    CrmSagaRecoveryScheduler crmSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob crmSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new CrmSagaRecoveryScheduler(
          dataSource, crmSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class CrmSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(CrmSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    CrmSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-crm")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-crm")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-crm")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-crm")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "CRM saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("CRM saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
