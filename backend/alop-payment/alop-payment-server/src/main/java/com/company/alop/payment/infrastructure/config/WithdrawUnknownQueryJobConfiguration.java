package com.company.alop.payment.infrastructure.config;

import com.company.alop.payment.application.service.WithdrawOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Scheduled reconciliation job scanning stale {@code UNKNOWN} withdraw_order rows
 * and querying provider truth via {@link WithdrawOrderService#reconcileUnknownWithdrawsBatch(int)}.
 * Never blindly retries payout submission.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.payment.withdraw-unknown-job", name = "enabled", havingValue = "true")
public class WithdrawUnknownQueryJobConfiguration {

  @Bean
  WithdrawUnknownQueryJobScheduler withdrawUnknownQueryJobScheduler(
      WithdrawOrderService withdrawOrderService,
      @Value("${alop.payment.withdraw-unknown-job.batch-size:50}") int batchSize) {
    return new WithdrawUnknownQueryJobScheduler(withdrawOrderService, batchSize);
  }

  static final class WithdrawUnknownQueryJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(WithdrawUnknownQueryJobScheduler.class);
    private final WithdrawOrderService withdrawOrderService;
    private final int batchSize;

    WithdrawUnknownQueryJobScheduler(WithdrawOrderService withdrawOrderService, int batchSize) {
      this.withdrawOrderService = withdrawOrderService;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.payment.withdraw-unknown-job.poll-delay-ms:60000}")
    void run() {
      try {
        int resolved = withdrawOrderService.reconcileUnknownWithdrawsBatch(batchSize);
        if (resolved > 0) {
          log.info("Reconciled {} UNKNOWN withdraw order(s) via provider status query", resolved);
        }
      } catch (Exception ex) {
        log.warn("UNKNOWN withdraw reconciliation cycle failed: {}", ex.getMessage());
      }
    }
  }
}
