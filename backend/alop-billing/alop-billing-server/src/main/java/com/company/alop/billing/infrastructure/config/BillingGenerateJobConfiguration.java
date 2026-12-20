package com.company.alop.billing.infrastructure.config;

import com.company.alop.billing.application.service.BillingService;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in idempotent periodic bill generation job reading active {@code billing_plan_item} rows. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.billing.generate-job", name = "enabled", havingValue = "true")
public class BillingGenerateJobConfiguration {

  @Bean
  BillingGenerateJobScheduler billingGenerateJobScheduler(
      BillingService billingService,
      @Value("${alop.billing.generate-job.batch-size:200}") int batchSize) {
    return new BillingGenerateJobScheduler(billingService, batchSize);
  }

  static final class BillingGenerateJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(BillingGenerateJobScheduler.class);
    private final BillingService billingService;
    private final int batchSize;

    BillingGenerateJobScheduler(BillingService billingService, int batchSize) {
      this.billingService = billingService;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.billing.generate-job.delay-ms:300000}")
    void run() {
      try {
        int created = billingService.generateDuePeriodicBills(LocalDate.now(ZoneOffset.UTC), batchSize);
        if (created > 0) {
          log.info("Generated {} periodic DRAFT bills", created);
        }
      } catch (Exception ex) {
        log.warn("Periodic bill generation cycle failed: {}", ex.getMessage());
      }
    }
  }
}
