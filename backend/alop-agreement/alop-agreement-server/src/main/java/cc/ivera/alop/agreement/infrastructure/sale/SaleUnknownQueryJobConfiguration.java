package cc.ivera.alop.agreement.infrastructure.sale;

import cc.ivera.alop.agreement.application.sale.SaleFilingProviderPort;
import cc.ivera.alop.agreement.application.sale.SaleMortgageQueryPort;
import cc.ivera.alop.agreement.application.sale.SalePresaleService;
import cc.ivera.alop.framework.lock.DistributedLockClient;
import java.time.Duration;
import java.util.UUID;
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
 * Opt-in scheduled reconciler for {@code UNKNOWN} online-filing and mortgage-disbursement records.
 * Defaults to fail-closed {@code unknownOnly()} adapters until real government/bank SDKs are supplied.
 * Uses a non-blocking {@link DistributedLockClient} lease when available so only one replica queries
 * external filing/mortgage providers per cycle.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.sales.unknown-query-job", name = "enabled", havingValue = "true")
public class SaleUnknownQueryJobConfiguration {

  @Bean
  @ConditionalOnMissingBean(SaleFilingProviderPort.class)
  SaleFilingProviderPort saleFilingProviderPort() {
    return SaleFilingProviderPort.unknownOnly();
  }

  @Bean
  @ConditionalOnMissingBean(SaleMortgageQueryPort.class)
  SaleMortgageQueryPort saleMortgageQueryPort() {
    return SaleMortgageQueryPort.unknownOnly();
  }

  @Bean
  SaleUnknownQueryScheduler saleUnknownQueryScheduler(
      SalePresaleService service,
      SaleFilingProviderPort filingPort,
      SaleMortgageQueryPort mortgagePort,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.sales.unknown-query-job.batch-size:50}") int batchSize,
      @Value("${alop.sales.unknown-query-job.lease-ms:50000}") long leaseMs) {
    return new SaleUnknownQueryScheduler(
        service, filingPort, mortgagePort, batchSize,
        lockClientProvider.getIfAvailable(), Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class SaleUnknownQueryScheduler {
    private static final Logger log = LoggerFactory.getLogger(SaleUnknownQueryScheduler.class);
    private static final String LOCK_KEY = "job:unknown-query:agreement-sales";
    private final SalePresaleService service;
    private final SaleFilingProviderPort filingPort;
    private final SaleMortgageQueryPort mortgagePort;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "agreement-" + UUID.randomUUID().toString().substring(0, 8);

    SaleUnknownQueryScheduler(
        SalePresaleService service,
        SaleFilingProviderPort filingPort,
        SaleMortgageQueryPort mortgagePort,
        int batchSize) {
      this(service, filingPort, mortgagePort, batchSize, null, Duration.ofSeconds(50));
    }

    SaleUnknownQueryScheduler(
        SalePresaleService service,
        SaleFilingProviderPort filingPort,
        SaleMortgageQueryPort mortgagePort,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.service = service;
      this.filingPort = filingPort;
      this.mortgagePort = mortgagePort;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.sales.unknown-query-job.delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping sale UNKNOWN query cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Sale UNKNOWN query distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int filings = service.reconcileUnknownFilings(filingPort, batchSize);
        if (fenceToken > 0L && lockClient != null && !lockClient.isFenceCurrent(LOCK_KEY, fenceToken)) {
          log.warn("Aborting sale UNKNOWN mortgage query batch: fenceToken={} superseded mid-cycle", fenceToken);
          return;
        }
        int mortgages = service.reconcileUnknownMortgages(mortgagePort, batchSize);
        if (filings > 0 || mortgages > 0) {
          log.info("Reconciled {} UNKNOWN filings and {} UNKNOWN mortgages (fenceToken={})",
              filings, mortgages, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Sale UNKNOWN reconciliation job failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
