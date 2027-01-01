package cc.ivera.alop.ap.infrastructure.config;

import cc.ivera.alop.ap.application.service.ApPayableService;
import cc.ivera.alop.ap.application.service.ApPayoutQueryPort;
import cc.ivera.alop.ap.infrastructure.integration.HttpApPayoutQueryAdapter;
import cc.ivera.alop.framework.lock.DistributedLockClient;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Opt-in scheduled reconciler for {@code UNKNOWN} AP payout requests (defaults fail-closed {@code unknownOnly()}).
 * Uses a non-blocking {@link DistributedLockClient} lease when available so multi-replica deployments
 * never issue duplicate external payout-query bursts.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.ap.unknown-query-job", name = "enabled", havingValue = "true")
public class ApPayoutUnknownQueryJobConfiguration {

  @Bean
  @ConditionalOnMissingBean(ApPayoutQueryPort.class)
  ApPayoutQueryPort apPayoutQueryPort(
      @Value("${alop.ap.payout-query.base-url:}") String baseUrl,
      @Value("${alop.ap.payout-query.hmac-secret:}") String hmacSecret,
      @Value("${alop.ap.payout-query.timeout:2s}") Duration timeout) {
    HttpApPayoutQueryAdapter adapter = new HttpApPayoutQueryAdapter(baseUrl, hmacSecret, timeout);
    return adapter.isConfigured() ? adapter : ApPayoutQueryPort.unknownOnly();
  }

  @Bean
  ApPayoutUnknownQueryScheduler apPayoutUnknownQueryScheduler(
      ApPayableService payableService,
      ApPayoutQueryPort queryPort,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.ap.unknown-query-job.batch-size:50}") int batchSize,
      @Value("${alop.ap.unknown-query-job.lease-ms:50000}") long leaseMs) {
    return new ApPayoutUnknownQueryScheduler(
        payableService, queryPort, batchSize,
        lockClientProvider.getIfAvailable(), Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class ApPayoutUnknownQueryScheduler {
    private static final Logger log = LoggerFactory.getLogger(ApPayoutUnknownQueryScheduler.class);
    private static final String LOCK_KEY = "job:unknown-query:ap-payout";
    private final ApPayableService payableService;
    private final ApPayoutQueryPort queryPort;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "ap-" + UUID.randomUUID().toString().substring(0, 8);

    ApPayoutUnknownQueryScheduler(
        ApPayableService payableService, ApPayoutQueryPort queryPort, int batchSize) {
      this(payableService, queryPort, batchSize, null, Duration.ofSeconds(50));
    }

    ApPayoutUnknownQueryScheduler(
        ApPayableService payableService,
        ApPayoutQueryPort queryPort,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.payableService = payableService;
      this.queryPort = queryPort;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.ap.unknown-query-job.delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping AP payout UNKNOWN query cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("AP payout UNKNOWN query distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int reconciled = payableService.reconcileUnknownPayouts(queryPort, batchSize);
        if (reconciled > 0) {
          log.info("Reconciled {} UNKNOWN AP payout requests (fenceToken={})", reconciled, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("AP payout UNKNOWN reconciliation cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
