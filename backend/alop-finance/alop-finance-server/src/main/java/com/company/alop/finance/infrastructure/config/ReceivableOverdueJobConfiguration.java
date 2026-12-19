package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.application.service.FinanceAllocationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in lock-free scheduled job transitioning past-due receivables to {@code OVERDUE} via CAS. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.finance.overdue-job", name = "enabled", havingValue = "true")
public class ReceivableOverdueJobConfiguration {

  @Bean
  ReceivableOverdueJobScheduler receivableOverdueJobScheduler(
      FinanceAllocationService allocationService,
      @Value("${alop.finance.overdue-job.batch-size:200}") int batchSize) {
    return new ReceivableOverdueJobScheduler(allocationService, batchSize);
  }

  static final class ReceivableOverdueJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReceivableOverdueJobScheduler.class);
    private final FinanceAllocationService allocationService;
    private final int batchSize;

    ReceivableOverdueJobScheduler(FinanceAllocationService allocationService, int batchSize) {
      this.allocationService = allocationService;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.finance.overdue-job.poll-delay-ms:60000}")
    void run() {
      try {
        int updated = allocationService.markOverdueReceivables(batchSize);
        if (updated > 0) {
          log.info("Marked {} receivable(s) as OVERDUE", updated);
        }
      } catch (Exception ex) {
        log.warn("Receivable overdue job cycle failed: {}", ex.getMessage());
      }
    }
  }
}
