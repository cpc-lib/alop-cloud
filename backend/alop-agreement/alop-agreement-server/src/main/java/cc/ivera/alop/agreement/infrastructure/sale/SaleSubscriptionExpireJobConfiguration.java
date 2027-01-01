package cc.ivera.alop.agreement.infrastructure.sale;

import cc.ivera.alop.agreement.application.sale.SalePresaleService;
import cc.ivera.alop.framework.lock.DistributedLockClient;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Opt-in scheduled job releasing overdue {@code DEPOSIT_PENDING} presale subscriptions via CAS.
 * Uses a non-blocking {@link DistributedLockClient} lease when available to avoid multi-replica
 * scan contention.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.sales.expire-job", name = "enabled", havingValue = "true")
public class SaleSubscriptionExpireJobConfiguration {

  @Bean
  SaleSubscriptionExpireScheduler saleSubscriptionExpireScheduler(
      SalePresaleService service,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.sales.expire-job.batch-size:100}") int batchSize,
      @Value("${alop.sales.expire-job.lease-ms:50000}") long leaseMs) {
    return new SaleSubscriptionExpireScheduler(
        service,
        batchSize,
        lockClientProvider.getIfAvailable(),
        Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class SaleSubscriptionExpireScheduler {
    private static final Logger log = LoggerFactory.getLogger(SaleSubscriptionExpireScheduler.class);
    private static final String LOCK_KEY = "job:expire:sale-subscription";
    private final SalePresaleService service;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "sale-expire-" + UUID.randomUUID().toString().substring(0, 8);

    SaleSubscriptionExpireScheduler(SalePresaleService service, int batchSize) {
      this(service, batchSize, null, Duration.ofSeconds(50));
    }

    SaleSubscriptionExpireScheduler(
        SalePresaleService service,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.service = service;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.sales.expire-job.delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping sale subscription expiry cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Sale subscription expiry distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int expired = service.expireOverdueSubscriptions(batchSize);
        if (expired > 0) {
          log.info("Expired {} overdue presale subscriptions (fenceToken={})", expired, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Sale subscription expiry job failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
