package cc.ivera.alop.finance.infrastructure.config;

import cc.ivera.alop.finance.application.service.FinanceAllocationService;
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
 * Opt-in lock-free scheduled job transitioning past-due receivables to {@code OVERDUE} via CAS.
 * Uses a non-blocking {@link DistributedLockClient} lease when available to avoid multi-replica
 * scan contention.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.finance.overdue-job", name = "enabled", havingValue = "true")
public class ReceivableOverdueJobConfiguration {

  @Bean
  ReceivableOverdueJobScheduler receivableOverdueJobScheduler(
      FinanceAllocationService allocationService,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.finance.overdue-job.batch-size:200}") int batchSize,
      @Value("${alop.finance.overdue-job.lease-ms:50000}") long leaseMs) {
    return new ReceivableOverdueJobScheduler(
        allocationService,
        batchSize,
        lockClientProvider.getIfAvailable(),
        Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class ReceivableOverdueJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReceivableOverdueJobScheduler.class);
    private static final String LOCK_KEY = "job:overdue:finance-receivable";
    private final FinanceAllocationService allocationService;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "finance-overdue-" + UUID.randomUUID().toString().substring(0, 8);

    ReceivableOverdueJobScheduler(FinanceAllocationService allocationService, int batchSize) {
      this(allocationService, batchSize, null, Duration.ofSeconds(50));
    }

    ReceivableOverdueJobScheduler(
        FinanceAllocationService allocationService,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.allocationService = allocationService;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.finance.overdue-job.poll-delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping receivable overdue cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Receivable overdue distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int updated = allocationService.markOverdueReceivables(batchSize);
        if (updated > 0) {
          log.info("Marked {} receivable(s) as OVERDUE (fenceToken={})", updated, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Receivable overdue job cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
