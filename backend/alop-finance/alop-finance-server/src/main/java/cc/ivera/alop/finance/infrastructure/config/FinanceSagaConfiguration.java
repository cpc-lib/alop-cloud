package cc.ivera.alop.finance.infrastructure.config;

import cc.ivera.alop.finance.application.saga.PaymentRefundPort;
import cc.ivera.alop.finance.application.saga.RefundReservationSagaCoordinator;
import cc.ivera.alop.finance.domain.repository.RefundReservationRepository;
import cc.ivera.alop.finance.infrastructure.client.HttpPaymentRefundClient;
import cc.ivera.alop.finance.infrastructure.persistence.mapper.ReconciliationCenterMapper;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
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
 * {@code alop-finance} refund reservation sagas (ADR-013).
 */
@Configuration(proxyBeanMethods = false)
public class FinanceSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(FinanceSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(PaymentRefundPort.class)
  PaymentRefundPort paymentRefundPort(
      @Value("${alop.payment.internal-base-url:}") String paymentBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    if (paymentBaseUrl != null && !paymentBaseUrl.isBlank()) {
      return new HttpPaymentRefundClient(paymentBaseUrl, internalAuthToken);
    }
    // Fail-safe: unconfigured Payment URL reports UNKNOWN so reservations are never falsely released.
    return (tenantId, refundRequestId) -> PaymentRefundPort.Outcome.UNKNOWN;
  }

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore financeSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink financeSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-finance tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-finance",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor financeSagaExecutor(
      SagaStore financeSagaStore,
      SagaAlertSink financeSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        financeSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        financeSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  RefundReservationSagaCoordinator refundReservationSagaCoordinator(
      RefundReservationRepository refundReservationRepository,
      PaymentRefundPort paymentRefundPort,
      DataSource dataSource,
      SagaStore financeSagaStore,
      DurableSagaExecutor financeSagaExecutor) {
    return new RefundReservationSagaCoordinator(
        refundReservationRepository,
        paymentRefundPort,
        dataSource,
        financeSagaStore,
        financeSagaExecutor);
  }

  @Bean
  SagaRecoveryJob financeSagaRecoveryJob(
      SagaStore financeSagaStore,
      DurableSagaExecutor financeSagaExecutor,
      RefundReservationSagaCoordinator refundReservationSagaCoordinator,
      SagaAlertSink financeSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        financeSagaStore,
        financeSagaExecutor,
        SagaRecoveryJob.registry(refundReservationSagaCoordinator.sagaDefinition()),
        financeSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class FinanceSagaRecoverySchedulerConfiguration {

    @Bean
    FinanceSagaRecoveryScheduler financeSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob financeSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new FinanceSagaRecoveryScheduler(
          dataSource, financeSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }

    @Bean
    FinanceSagaMetricsPoller financeSagaMetricsPoller(
        SqlSessionFactory sqlSessionFactory,
        ObjectProvider<MeterRegistry> meterRegistryProvider,
        @Value("${alop.saga.reconciliation.stale-refund-minutes:15}") int staleRefundMinutes) {
      return new FinanceSagaMetricsPoller(
          sqlSessionFactory,
          meterRegistryProvider.getIfAvailable(),
          Clock.systemUTC(),
          staleRefundMinutes);
    }
  }

  /**
   * Periodically refreshes Saga backlog & discrepancy alert gauges for Prometheus/Alertmanager:
   * {@code alop.saga.backlog}, {@code alop.saga.lease_expired.backlog},
   * {@code alop.saga.step.unknown.backlog}, and {@code alop.saga.discrepancy.refund_reservation_unreconciled}.
   */
  static final class FinanceSagaMetricsPoller {
    private static final Logger metricsLog =
        LoggerFactory.getLogger(FinanceSagaMetricsPoller.class);
    private final SqlSessionFactory sqlSessionFactory;
    private final Clock clock;
    private final int staleRefundMinutes;
    private final AtomicLong manualIntervention = new AtomicLong();
    private final AtomicLong retryWait = new AtomicLong();
    private final AtomicLong compensating = new AtomicLong();
    private final AtomicLong leaseExpired = new AtomicLong();
    private final AtomicLong unknownSteps = new AtomicLong();
    private final AtomicLong unreconciledRefundReservations = new AtomicLong();

    FinanceSagaMetricsPoller(DataSource dataSource, MeterRegistry registry, Clock clock, int staleRefundMinutes) {
      this(
          MybatisSqlSessionFactoryHelper.build(
              dataSource,
              List.of(ReconciliationCenterMapper.class),
              List.of("mapper/ReconciliationCenterMapper.xml")),
          registry,
          clock,
          staleRefundMinutes);
    }

    FinanceSagaMetricsPoller(
        SqlSessionFactory sqlSessionFactory,
        MeterRegistry registry,
        Clock clock,
        int staleRefundMinutes) {
      this.sqlSessionFactory = sqlSessionFactory;
      this.clock = clock == null ? Clock.systemUTC() : clock;
      this.staleRefundMinutes = Math.max(0, staleRefundMinutes);
      if (registry != null) {
        Gauge.builder("alop.saga.backlog", manualIntervention, AtomicLong::get)
            .tag("service", "alop-finance").tag("status", "MANUAL_INTERVENTION").register(registry);
        Gauge.builder("alop.saga.backlog", retryWait, AtomicLong::get)
            .tag("service", "alop-finance").tag("status", "RETRY_WAIT").register(registry);
        Gauge.builder("alop.saga.backlog", compensating, AtomicLong::get)
            .tag("service", "alop-finance").tag("status", "COMPENSATING").register(registry);
        Gauge.builder("alop.saga.lease_expired.backlog", leaseExpired, AtomicLong::get)
            .tag("service", "alop-finance").register(registry);
        Gauge.builder("alop.saga.step.unknown.backlog", unknownSteps, AtomicLong::get)
            .tag("service", "alop-finance").register(registry);
        Gauge.builder("alop.saga.discrepancy.refund_reservation_unreconciled",
                unreconciledRefundReservations, AtomicLong::get)
            .tag("service", "alop-finance").register(registry);
      }
    }

    @Scheduled(fixedDelayString = "${alop.observability.db-gauges.delay-ms:30000}")
    void refresh() {
      LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
      LocalDateTime staleBefore = now.minusMinutes(staleRefundMinutes);
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        ReconciliationCenterMapper mapper = session.getMapper(ReconciliationCenterMapper.class);
        long manual = mapper.countAllSagasByStatus("MANUAL_INTERVENTION");
        long retry = mapper.countAllSagasByStatus("RETRY_WAIT");
        long comp = mapper.countAllSagasByStatus("COMPENSATING");
        long expired = mapper.countAllLeaseExpiredSagas(now);
        long unknown = mapper.countAllUnknownSagaSteps();
        long unreconciledRefund = mapper.countAllUnreconciledRefundReservations(staleBefore);

        manualIntervention.set(manual);
        retryWait.set(retry);
        compensating.set(comp);
        leaseExpired.set(expired);
        unknownSteps.set(unknown);
        unreconciledRefundReservations.set(unreconciledRefund);

        if (manual > 0 || expired > 0 || unknown > 0 || unreconciledRefund > 0) {
          metricsLog.warn(
              "[SAGA_RECONCILIATION_ALERT] service=alop-finance manualIntervention={} retryWait={} "
                  + "compensating={} leaseExpired={} unknownSteps={} unreconciledRefundReservations={}",
              manual, retry, comp, expired, unknown, unreconciledRefund);
        }
      } catch (Exception ex) {
        metricsLog.warn("Finance saga metrics gauge refresh failed: {}", ex.getMessage());
      }
    }
  }

  static final class FinanceSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(FinanceSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    FinanceSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-finance")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-finance")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-finance")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-finance")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Finance saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Finance saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
