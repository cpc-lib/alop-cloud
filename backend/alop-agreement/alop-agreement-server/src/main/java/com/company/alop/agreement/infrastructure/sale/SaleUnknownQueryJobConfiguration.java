package com.company.alop.agreement.infrastructure.sale;

import com.company.alop.agreement.application.sale.SaleFilingProviderPort;
import com.company.alop.agreement.application.sale.SaleMortgageQueryPort;
import com.company.alop.agreement.application.sale.SalePresaleService;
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
 * Opt-in scheduled reconciler for {@code UNKNOWN} online-filing and mortgage-disbursement records.
 * Defaults to fail-closed {@code unknownOnly()} adapters until real government/bank SDKs are supplied.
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
      @Value("${alop.sales.unknown-query-job.batch-size:50}") int batchSize) {
    return new SaleUnknownQueryScheduler(service, filingPort, mortgagePort, batchSize);
  }

  static final class SaleUnknownQueryScheduler {
    private static final Logger log = LoggerFactory.getLogger(SaleUnknownQueryScheduler.class);
    private final SalePresaleService service;
    private final SaleFilingProviderPort filingPort;
    private final SaleMortgageQueryPort mortgagePort;
    private final int batchSize;

    SaleUnknownQueryScheduler(
        SalePresaleService service,
        SaleFilingProviderPort filingPort,
        SaleMortgageQueryPort mortgagePort,
        int batchSize) {
      this.service = service;
      this.filingPort = filingPort;
      this.mortgagePort = mortgagePort;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.sales.unknown-query-job.delay-ms:60000}")
    void run() {
      try {
        int filings = service.reconcileUnknownFilings(filingPort, batchSize);
        int mortgages = service.reconcileUnknownMortgages(mortgagePort, batchSize);
        if (filings > 0 || mortgages > 0) {
          log.info("Reconciled {} UNKNOWN filings and {} UNKNOWN mortgages", filings, mortgages);
        }
      } catch (Exception ex) {
        log.warn("Sale UNKNOWN reconciliation job failed: {}", ex.getMessage());
      }
    }
  }
}
