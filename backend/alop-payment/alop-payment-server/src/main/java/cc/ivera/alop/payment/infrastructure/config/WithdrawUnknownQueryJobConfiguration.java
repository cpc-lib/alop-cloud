package cc.ivera.alop.payment.infrastructure.config;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.payment.application.service.WithdrawOrderService;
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
 * Scheduled reconciliation job scanning stale {@code UNKNOWN} withdraw_order rows
 * and querying provider truth via {@link WithdrawOrderService#reconcileUnknownWithdrawsBatch(int)}.
 * Never blindly retries payout submission. Uses a non-blocking {@link DistributedLockClient} lease
 * when available so multi-replica deployments never double-query payment providers per cycle.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.payment.withdraw-unknown-job", name = "enabled", havingValue = "true")
public class WithdrawUnknownQueryJobConfiguration {

  @Bean
  WithdrawUnknownQueryJobScheduler withdrawUnknownQueryJobScheduler(
      WithdrawOrderService withdrawOrderService,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.payment.withdraw-unknown-job.batch-size:50}") int batchSize,
      @Value("${alop.payment.withdraw-unknown-job.lease-ms:50000}") long leaseMs) {
    return new WithdrawUnknownQueryJobScheduler(
        withdrawOrderService, batchSize,
        lockClientProvider.getIfAvailable(), Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class WithdrawUnknownQueryJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(WithdrawUnknownQueryJobScheduler.class);
    private static final String LOCK_KEY = "job:unknown-query:payment-withdraw";
    private final WithdrawOrderService withdrawOrderService;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "payment-" + UUID.randomUUID().toString().substring(0, 8);

    WithdrawUnknownQueryJobScheduler(WithdrawOrderService withdrawOrderService, int batchSize) {
      this(withdrawOrderService, batchSize, null, Duration.ofSeconds(50));
    }

    WithdrawUnknownQueryJobScheduler(
        WithdrawOrderService withdrawOrderService,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.withdrawOrderService = withdrawOrderService;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.payment.withdraw-unknown-job.poll-delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping UNKNOWN withdraw query cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("UNKNOWN withdraw query distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int resolved = withdrawOrderService.reconcileUnknownWithdrawsBatch(batchSize);
        if (resolved > 0) {
          log.info("Reconciled {} UNKNOWN withdraw order(s) via provider status query (fenceToken={})",
              resolved, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("UNKNOWN withdraw reconciliation cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
