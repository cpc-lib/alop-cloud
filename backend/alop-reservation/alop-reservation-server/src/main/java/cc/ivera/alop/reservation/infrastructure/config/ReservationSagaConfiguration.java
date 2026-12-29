package cc.ivera.alop.reservation.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.reservation.application.saga.CommitReservationSaga;
import cc.ivera.alop.reservation.application.service.ReservationService;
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
 * {@code alop-reservation} commit sagas.
 */
@Configuration(proxyBeanMethods = false)
public class ReservationSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(ReservationSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore reservationSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink reservationSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-reservation tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-reservation",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor reservationSagaExecutor(
      SagaStore reservationSagaStore,
      SagaAlertSink reservationSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        reservationSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        reservationSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  CommitReservationSaga commitReservationSaga(
      ReservationService reservationService,
      DataSource dataSource,
      SagaStore reservationSagaStore,
      DurableSagaExecutor reservationSagaExecutor) {
    return new CommitReservationSaga(
        reservationService, dataSource, reservationSagaStore, reservationSagaExecutor);
  }

  @Bean
  SagaRecoveryJob reservationSagaRecoveryJob(
      SagaStore reservationSagaStore,
      DurableSagaExecutor reservationSagaExecutor,
      CommitReservationSaga commitReservationSaga,
      SagaAlertSink reservationSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        reservationSagaStore,
        reservationSagaExecutor,
        SagaRecoveryJob.registry(commitReservationSaga.recoveryDefinition(null)),
        reservationSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class ReservationSagaRecoverySchedulerConfiguration {

    @Bean
    ReservationSagaRecoveryScheduler reservationSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob reservationSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new ReservationSagaRecoveryScheduler(
          dataSource, reservationSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class ReservationSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(ReservationSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    ReservationSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-reservation")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-reservation")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-reservation")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-reservation")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Reservation saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Reservation saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
