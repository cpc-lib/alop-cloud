package cc.ivera.alop.payment.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.payment.application.saga.FinanceRefundReservationPort;
import cc.ivera.alop.payment.application.saga.RefundReservationSaga;
import cc.ivera.alop.payment.domain.model.Money;
import cc.ivera.alop.payment.domain.policy.RefundApprovalPolicy;
import cc.ivera.alop.payment.domain.repository.RefundOrderRepository;
import cc.ivera.alop.payment.domain.service.RefundDomainService;
import cc.ivera.alop.payment.infrastructure.client.HttpFinanceRefundReservationClient;
import cc.ivera.alop.payment.infrastructure.persistence.repository.MyBatisRefundOrderRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.time.Clock;
import javax.sql.DataSource;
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
 * {@code alop-payment} refund reservation sagas (ADR-013).
 */
@Configuration(proxyBeanMethods = false)
public class PaymentSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(PaymentSagaConfiguration.class);

  @Bean
  @ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "false", matchIfMissing = true)
  @ConditionalOnMissingBean(FinanceRefundReservationPort.class)
  FinanceRefundReservationPort financeRefundReservationPort(
      @Value("${alop.finance.internal-base-url:}") String financeBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    if (financeBaseUrl != null && !financeBaseUrl.isBlank()) {
      return new HttpFinanceRefundReservationClient(financeBaseUrl, internalAuthToken);
    }
    return new FailClosedFinanceRefundReservationPort();
  }

  @Bean
  @ConditionalOnMissingBean(RefundDomainService.class)
  RefundDomainService refundDomainService() {
    return new RefundDomainService(RefundApprovalPolicy.defaultCnyPolicy());
  }

  @Bean
  @ConditionalOnMissingBean(RefundOrderRepository.class)
  RefundOrderRepository paymentRefundOrderRepository(SqlSessionFactory sqlSessionFactory) {
    return new MyBatisRefundOrderRepository(sqlSessionFactory);
  }

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore paymentSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink paymentSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-payment tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-payment",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor paymentSagaExecutor(
      SagaStore paymentSagaStore,
      SagaAlertSink paymentSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        paymentSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        paymentSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  RefundReservationSaga refundReservationSaga(
      FinanceRefundReservationPort financePort,
      RefundDomainService refundDomainService,
      DataSource dataSource,
      SagaStore paymentSagaStore,
      DurableSagaExecutor paymentSagaExecutor,
      ObjectProvider<RefundOrderRepository> refundOrderRepositoryProvider) {
    return new RefundReservationSaga(
        financePort,
        refundDomainService,
        dataSource,
        paymentSagaStore,
        paymentSagaExecutor,
        refundOrderRepositoryProvider.getIfAvailable());
  }

  @Bean
  SagaRecoveryJob paymentSagaRecoveryJob(
      SagaStore paymentSagaStore,
      DurableSagaExecutor paymentSagaExecutor,
      RefundReservationSaga refundReservationSaga,
      SagaAlertSink paymentSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        paymentSagaStore,
        paymentSagaExecutor,
        SagaRecoveryJob.registry(refundReservationSaga.recoveryDefinitions()),
        paymentSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class PaymentSagaRecoverySchedulerConfiguration {

    @Bean
    PaymentSagaRecoveryScheduler paymentSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob paymentSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new PaymentSagaRecoveryScheduler(
          dataSource, paymentSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class PaymentSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(PaymentSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    PaymentSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-payment")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-payment")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-payment")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-payment")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Payment saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Payment saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }

  private static final class FailClosedFinanceRefundReservationPort
      implements FinanceRefundReservationPort {
    @Override
    public String reserveRefundAmount(
        long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId) {
      throw new IllegalStateException("alop.finance.internal-base-url is not configured");
    }

    @Override
    public void confirmRefundReservation(long tenantId, String reservationId, String refundNo) {
      throw new IllegalStateException("alop.finance.internal-base-url is not configured");
    }

    @Override
    public void releaseRefundReservation(long tenantId, String reservationId, String reason) {
      throw new IllegalStateException("alop.finance.internal-base-url is not configured");
    }
  }
}
