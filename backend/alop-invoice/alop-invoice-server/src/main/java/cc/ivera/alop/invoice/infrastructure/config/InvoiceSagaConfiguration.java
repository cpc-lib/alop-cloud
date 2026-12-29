package cc.ivera.alop.invoice.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.invoice.application.saga.InvoiceEmailDeliverySaga;
import cc.ivera.alop.invoice.application.saga.InvoiceQuotaSaga;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import cc.ivera.alop.invoice.infrastructure.integration.HttpFinanceInvoiceQuotaAdapter;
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
 * {@code alop-invoice} quota reservation and email delivery sagas.
 */
@Configuration(proxyBeanMethods = false)
public class InvoiceSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(InvoiceSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(InvoiceQuotaReservationPort.class)
  InvoiceQuotaReservationPort invoiceQuotaReservationPort(
      @Value("${alop.finance.internal-base-url:}") String financeInternalBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    return new HttpFinanceInvoiceQuotaAdapter(financeInternalBaseUrl, internalAuthToken);
  }

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore invoiceSagaStore(SnowflakeIdGenerator ids) {
    return new JdbcSagaStore(ids::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink invoiceSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-invoice tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-invoice",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor invoiceSagaExecutor(
      SagaStore invoiceSagaStore,
      SagaAlertSink invoiceSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        invoiceSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        invoiceSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  InvoiceQuotaSaga invoiceQuotaSaga(
      InvoiceQuotaReservationPort quotaPort,
      DataSource dataSource,
      SagaStore invoiceSagaStore,
      DurableSagaExecutor invoiceSagaExecutor) {
    return new InvoiceQuotaSaga(quotaPort, dataSource, invoiceSagaStore, invoiceSagaExecutor);
  }

  @Bean
  SagaRecoveryJob invoiceSagaRecoveryJob(
      SagaStore invoiceSagaStore,
      DurableSagaExecutor invoiceSagaExecutor,
      InvoiceQuotaSaga invoiceQuotaSaga,
      ObjectProvider<InvoiceEmailDeliverySaga> emailDeliverySagaProvider,
      SagaAlertSink invoiceSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    InvoiceEmailDeliverySaga deliverySaga = emailDeliverySagaProvider.getIfAvailable();
    SagaDefinition emailDef = deliverySaga != null
        ? deliverySaga.recoveryDefinition()
        : SagaDefinition.of(
            InvoiceEmailDeliverySaga.SAGA_TYPE,
            new SagaDefinition.Step(
                InvoiceEmailDeliverySaga.STEP_CREATE_INSTRUCTION, 1,
                ctx -> SagaStepResult.completed(), null),
            new SagaDefinition.Step(
                InvoiceEmailDeliverySaga.STEP_EMIT_DELIVERY_EVENT, 2,
                ctx -> SagaStepResult.completed(), null));
    return new SagaRecoveryJob(
        invoiceSagaStore,
        invoiceSagaExecutor,
        SagaRecoveryJob.registry(invoiceQuotaSaga.recoveryDefinition(null, null), emailDef),
        invoiceSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class InvoiceSagaRecoverySchedulerConfiguration {

    @Bean
    InvoiceSagaRecoveryScheduler invoiceSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob invoiceSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new InvoiceSagaRecoveryScheduler(
          dataSource, invoiceSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class InvoiceSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(InvoiceSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    InvoiceSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-invoice")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-invoice")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-invoice")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-invoice")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Invoice saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Invoice saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
