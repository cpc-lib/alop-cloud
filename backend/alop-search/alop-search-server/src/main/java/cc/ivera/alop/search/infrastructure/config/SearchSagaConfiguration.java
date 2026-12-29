package cc.ivera.alop.search.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.search.application.saga.TenantReindexSaga;
import cc.ivera.alop.search.domain.repository.SearchDocumentRepository;
import cc.ivera.alop.search.infrastructure.integration.InMemorySearchIndexGateway;
import cc.ivera.alop.search.infrastructure.integration.SearchIndexGateway;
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
 * {@code alop-search} tenant reindex sagas.
 */
@Configuration(proxyBeanMethods = false)
public class SearchSagaConfiguration {

  private static final Logger log = LoggerFactory.getLogger(SearchSagaConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(SagaStore.class)
  SagaStore searchSagaStore(SnowflakeIdGenerator searchIdGenerator) {
    return new JdbcSagaStore(searchIdGenerator::nextId, Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SagaAlertSink.class)
  SagaAlertSink searchSagaAlertSink(ObjectProvider<MeterRegistry> meterRegistryProvider) {
    MeterRegistry registry = meterRegistryProvider.getIfAvailable();
    return (saga, reason) -> {
      log.error(
          "[SAGA_MANUAL_INTERVENTION] service=alop-search tenantId={} sagaType={} sagaKey={} sagaId={} reason={}",
          saga.tenantId(), saga.sagaType(), saga.sagaKey(), saga.id(), reason);
      if (registry != null) {
        registry.counter(
            "alop.saga.manual_intervention",
            "service", "alop-search",
            "saga_type", saga.sagaType()).increment();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(DurableSagaExecutor.class)
  DurableSagaExecutor searchSagaExecutor(
      SagaStore searchSagaStore,
      SagaAlertSink searchSagaAlertSink,
      @Value("${alop.saga.retry.base-delay-seconds:5}") int baseDelaySeconds,
      @Value("${alop.saga.retry.max-attempts:5}") int maxAttempts) {
    return new DurableSagaExecutor(
        searchSagaStore,
        new SagaRetryPolicy(baseDelaySeconds, maxAttempts),
        searchSagaAlertSink,
        Clock.systemUTC());
  }

  @Bean
  @ConditionalOnMissingBean(SearchIndexGateway.class)
  SearchIndexGateway defaultSearchIndexGateway() {
    return new InMemorySearchIndexGateway();
  }

  @Bean
  TenantReindexSaga tenantReindexSaga(
      SearchDocumentRepository searchDocumentRepository,
      SearchIndexGateway searchIndexGateway,
      DataSource dataSource,
      SagaStore searchSagaStore,
      DurableSagaExecutor searchSagaExecutor) {
    return new TenantReindexSaga(
        searchDocumentRepository, searchIndexGateway, Clock.systemUTC(),
        dataSource, searchSagaStore, searchSagaExecutor);
  }

  @Bean
  SagaRecoveryJob searchSagaRecoveryJob(
      SagaStore searchSagaStore,
      DurableSagaExecutor searchSagaExecutor,
      TenantReindexSaga tenantReindexSaga,
      SagaAlertSink searchSagaAlertSink,
      @Value("${alop.saga.recovery.lease-seconds:60}") int leaseSeconds) {
    return new SagaRecoveryJob(
        searchSagaStore,
        searchSagaExecutor,
        SagaRecoveryJob.registry(tenantReindexSaga.recoveryDefinition()),
        searchSagaAlertSink,
        Clock.systemUTC(),
        leaseSeconds);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  @ConditionalOnProperty(prefix = "alop.saga.recovery", name = "enabled", havingValue = "true")
  static class SearchSagaRecoverySchedulerConfiguration {

    @Bean
    SearchSagaRecoveryScheduler searchSagaRecoveryScheduler(
        DataSource dataSource,
        SagaRecoveryJob searchSagaRecoveryJob,
        @Value("${alop.saga.recovery.batch-size:50}") int batchSize,
        ObjectProvider<MeterRegistry> meterRegistryProvider) {
      return new SearchSagaRecoveryScheduler(
          dataSource, searchSagaRecoveryJob, batchSize, meterRegistryProvider.getIfAvailable());
    }
  }

  static final class SearchSagaRecoveryScheduler {
    private static final Logger schedulerLog =
        LoggerFactory.getLogger(SearchSagaRecoveryScheduler.class);
    private final DataSource dataSource;
    private final SagaRecoveryJob recoveryJob;
    private final int batchSize;
    private final MeterRegistry meterRegistry;

    SearchSagaRecoveryScheduler(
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
          meterRegistry.counter("alop.saga.recovery.claimed", "service", "alop-search")
              .increment(outcome.claimed());
          meterRegistry.counter("alop.saga.recovery.driven", "service", "alop-search")
              .increment(outcome.driven());
          meterRegistry.counter("alop.saga.recovery.parked", "service", "alop-search")
              .increment(outcome.parked());
          meterRegistry.counter("alop.saga.recovery.lease_expired", "service", "alop-search")
              .increment(outcome.leaseExpired());
        }
        if (outcome.claimed() > 0) {
          schedulerLog.info(
              "Search saga recovery pass: claimed={}, driven={}, parked={}, skipped={}, leaseExpired={}",
              outcome.claimed(), outcome.driven(), outcome.parked(), outcome.skipped(),
              outcome.leaseExpired());
        }
      } catch (Exception ex) {
        schedulerLog.warn("Search saga recovery cycle failed: {}", ex.getMessage());
      }
    }
  }
}
