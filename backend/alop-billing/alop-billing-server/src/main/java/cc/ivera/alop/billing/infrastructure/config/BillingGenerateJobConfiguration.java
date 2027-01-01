package cc.ivera.alop.billing.infrastructure.config;

import cc.ivera.alop.billing.application.service.BillingService;
import cc.ivera.alop.framework.lock.DistributedLockClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
 * Opt-in idempotent periodic bill generation job reading active {@code billing_plan_item} rows.
 * Uses a non-blocking {@link DistributedLockClient} lease when available to avoid multi-replica
 * batch contention.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.billing.generate-job", name = "enabled", havingValue = "true")
public class BillingGenerateJobConfiguration {

  @Bean
  BillingGenerateJobScheduler billingGenerateJobScheduler(
      BillingService billingService,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.billing.generate-job.batch-size:200}") int batchSize,
      @Value("${alop.billing.generate-job.lease-ms:240000}") long leaseMs) {
    return new BillingGenerateJobScheduler(
        billingService,
        batchSize,
        lockClientProvider.getIfAvailable(),
        Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class BillingGenerateJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(BillingGenerateJobScheduler.class);
    private static final String LOCK_KEY = "job:periodic:billing-generate";
    private final BillingService billingService;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "billing-gen-" + UUID.randomUUID().toString().substring(0, 8);

    BillingGenerateJobScheduler(BillingService billingService, int batchSize) {
      this(billingService, batchSize, null, Duration.ofSeconds(240));
    }

    BillingGenerateJobScheduler(
        BillingService billingService,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.billingService = billingService;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(240) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.billing.generate-job.delay-ms:300000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping periodic bill generation cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Periodic bill generation distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int created = billingService.generateDuePeriodicBills(LocalDate.now(ZoneOffset.UTC), batchSize);
        if (created > 0) {
          log.info("Generated {} periodic DRAFT bills (fenceToken={})", created, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Periodic bill generation cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
