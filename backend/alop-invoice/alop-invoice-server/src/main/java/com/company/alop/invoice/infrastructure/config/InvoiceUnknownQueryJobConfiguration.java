package com.company.alop.invoice.infrastructure.config;

import com.company.alop.invoice.application.service.InvoiceProviderQueryPort;
import com.company.alop.invoice.application.service.InvoiceService;
import com.company.alop.invoice.infrastructure.integration.HttpInvoiceProviderQueryAdapter;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
      @Value("${alop.invoice.unknown-query-job.batch-size:50}") int batchSize) {
    return new InvoiceUnknownQueryScheduler(invoiceService, queryPort, batchSize);
  }

  static final class InvoiceUnknownQueryScheduler {
    private static final Logger log = LoggerFactory.getLogger(InvoiceUnknownQueryScheduler.class);
    private final InvoiceService invoiceService;
    private final InvoiceProviderQueryPort queryPort;
    private final int batchSize;

    InvoiceUnknownQueryScheduler(
        InvoiceService invoiceService, InvoiceProviderQueryPort queryPort, int batchSize) {
      this.invoiceService = invoiceService;
      this.queryPort = queryPort;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.invoice.unknown-query-job.delay-ms:60000}")
    void run() {
      try {
        int issued = invoiceService.reconcileUnknownInvoices(queryPort, batchSize);
        int redFlushed = invoiceService.reconcileUnknownRedFlushes(queryPort, batchSize);
        if (issued > 0 || redFlushed > 0) {
          log.info("Reconciled {} UNKNOWN invoice applications and {} UNKNOWN red-flush applications",
              issued, redFlushed);
        }
      } catch (Exception ex) {
        log.warn("Invoice UNKNOWN reconciliation job failed: {}", ex.getMessage());
      }
    }
  }
}
