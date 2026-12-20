package com.company.alop.agreement.infrastructure.sale;

import com.company.alop.agreement.application.sale.SalePresaleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in scheduled job releasing overdue {@code DEPOSIT_PENDING} presale subscriptions via CAS. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.sales.expire-job", name = "enabled", havingValue = "true")
public class SaleSubscriptionExpireJobConfiguration {

  @Bean
  SaleSubscriptionExpireScheduler saleSubscriptionExpireScheduler(
      SalePresaleService service,
      @Value("${alop.sales.expire-job.batch-size:100}") int batchSize) {
    return new SaleSubscriptionExpireScheduler(service, batchSize);
  }

  static final class SaleSubscriptionExpireScheduler {
    private static final Logger log = LoggerFactory.getLogger(SaleSubscriptionExpireScheduler.class);
    private final SalePresaleService service;
    private final int batchSize;

    SaleSubscriptionExpireScheduler(SalePresaleService service, int batchSize) {
      this.service = service;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.sales.expire-job.delay-ms:60000}")
    void run() {
      try {
        int expired = service.expireOverdueSubscriptions(batchSize);
        if (expired > 0) {
          log.info("Expired {} overdue presale subscriptions", expired);
        }
      } catch (Exception ex) {
        log.warn("Sale subscription expiry job failed: {}", ex.getMessage());
      }
    }
  }
}
