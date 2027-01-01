package cc.ivera.alop.invoice.infrastructure.config;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.invoice.application.service.InvoiceProviderQueryPort;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import cc.ivera.alop.invoice.infrastructure.integration.HttpInvoiceProviderQueryAdapter;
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
 * Opt-in scheduled reconciler for {@code UNKNOWN} invoice-issue and red-flush applications.
 * Defaults to fail-closed {@code unknownOnly()} until a real tax-provider SDK is wired.
 * Uses a non-blocking {@link DistributedLockClient} lease when available to avoid multi-replica query amplification.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.invoice.unknown-query-job", name = "enabled", havingValue = "true")
public class InvoiceUnknownQueryJobConfiguration {

  @Bean
  @ConditionalOnMissingBean(InvoiceProviderQueryPort.class)
  InvoiceProviderQueryPort invoiceProviderQueryPort(
      @Value("${alop.invoice.provider-query.base-url:}") String baseUrl,
      @Value("${alop.invoice.provider-query.api-key:}") String apiKey,
      @Value("${alop.invoice.provider-query.timeout:2s}") Duration timeout) {
    HttpInvoiceProviderQueryAdapter adapter = new HttpInvoiceProviderQueryAdapter(baseUrl, apiKey, timeout);
    return adapter.isConfigured() ? adapter : InvoiceProviderQueryPort.unknownOnly();
  }

  @Bean
  InvoiceUnknownQueryScheduler invoiceUnknownQueryScheduler(
      InvoiceService invoiceService,
      InvoiceProviderQueryPort queryPort,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.invoice.unknown-query-job.batch-size:50}") int batchSize,
      @Value("${alop.invoice.unknown-query-job.lease-ms:50000}") long leaseMs) {
    return new InvoiceUnknownQueryScheduler(
        invoiceService, queryPort, batchSize,
        lockClientProvider.getIfAvailable(), Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class InvoiceUnknownQueryScheduler {
    private static final Logger log = LoggerFactory.getLogger(InvoiceUnknownQueryScheduler.class);
    private static final String LOCK_KEY = "job:unknown-query:invoice";
    private final InvoiceService invoiceService;
    private final InvoiceProviderQueryPort queryPort;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "invoice-" + UUID.randomUUID().toString().substring(0, 8);

    InvoiceUnknownQueryScheduler(
        InvoiceService invoiceService, InvoiceProviderQueryPort queryPort, int batchSize) {
      this(invoiceService, queryPort, batchSize, null, Duration.ofSeconds(50));
    }

    InvoiceUnknownQueryScheduler(
        InvoiceService invoiceService,
        InvoiceProviderQueryPort queryPort,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.invoiceService = invoiceService;
      this.queryPort = queryPort;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.invoice.unknown-query-job.delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping invoice UNKNOWN query cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Invoice UNKNOWN query distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int issued = invoiceService.reconcileUnknownInvoices(queryPort, batchSize);
        if (fenceToken > 0L && lockClient != null && !lockClient.isFenceCurrent(LOCK_KEY, fenceToken)) {
          log.warn("Aborting UNKNOWN red-flush query batch: fenceToken={} superseded mid-cycle", fenceToken);
          return;
        }
        int redFlushed = invoiceService.reconcileUnknownRedFlushes(queryPort, batchSize);
        if (issued > 0 || redFlushed > 0) {
          log.info("Reconciled {} UNKNOWN invoice applications and {} UNKNOWN red-flush applications (fenceToken={})",
              issued, redFlushed, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Invoice UNKNOWN reconciliation job failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
