package cc.ivera.alop.notification.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.notification.application.saga.NotificationFallbackCoordinator;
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
 * {@code alop-notification} delivery fallback & escalation sagas.
 */
@Configuration(proxyBeanMethods = false)
public class NotificationSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(NotificationSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore notificationSagaStore(SnowflakeIdGenerator notificationIdGenerator) {
    return new JdbcSagaStore(notificationIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink notificationSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-notification tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-notification",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor notificationSagaExecutor(
      SagaStore notificationSagaStore,
      SagaAlertSink notificationSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        notificationSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        notificationSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  NotificationFallbackCoordinator notificationFallbackCoordinator(
      DataSource dataSource,
      SagaStore notificationSagaStore,
      DurableSagaExecutor notificationSagaExecutor,
      ObjectProvider<NotificationFallbackCoordinator.FallbackActionPort> actionPortProvider) {
    return new NotificationFallbackCoordinator(
        dataSource, notificationSagaStore, notificationSagaExecutor,
        actionPortProvider.getIfAvailable(NotificationFallbackCoordinator.FallbackActionPort::noop));
  }

  @Bean
  SagaRecoveryJob notificationSagaRecoveryJob(
      SagaStore notificationSagaStore,
      DurableSagaExecutor notificationSagaExecutor,
      NotificationFallbackCoordinator notificationFallbackCoordinator,
      SagaAlertSink notificationSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        notificationSagaStore,
        notificationSagaExecutor,
        SagaRecoveryJob.registry(notificationFallbackCoordinator.recoveryDefinition()),
        notificationSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class NotificationSagaRecoverySchedulerConfiguration {

    @Bean
    NotificationSagaRecoveryScheduler notificationSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob notificationSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new NotificationSagaRecoveryScheduler(
          dataSource, notificationSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class NotificationSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(NotificationSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    NotificationSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-notification")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-notification")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-notification")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-notification")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Notification saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Notification saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
