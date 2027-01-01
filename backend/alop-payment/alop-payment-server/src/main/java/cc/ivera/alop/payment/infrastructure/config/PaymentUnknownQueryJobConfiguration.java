package cc.ivera.alop.payment.infrastructure.config;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.payment.application.service.PaymentLifecycleService;
import cc.ivera.alop.payment.application.service.PaymentProviderQueryPort;
import cc.ivera.alop.payment.infrastructure.integration.HttpPaymentProviderQueryAdapter;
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
 * Opt-in lock-free scheduled jobs actively reconciling {@code UNKNOWN} payments and refunds
 * via {@link PaymentProviderQueryPort} without blind retries or forced success. Uses a
 * non-blocking {@link DistributedLockClient} lease when available so multi-replica deployments
 * never double-query payment providers in the same cycle.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.payment.unknown-query-job", name = "enabled", havingValue = "true")
public class PaymentUnknownQueryJobConfiguration {

  @Bean
  @ConditionalOnMissingBean(PaymentProviderQueryPort.class)
  PaymentProviderQueryPort defaultPaymentProviderQueryPort(
      @Value("${alop.payment.provider-query.base-url:}") String baseUrl,
      @Value("${alop.payment.provider-query.hmac-secret:}") String hmacSecret,
      @Value("${alop.payment.provider-query.timeout:2s}") Duration timeout) {
    HttpPaymentProviderQueryAdapter adapter = new HttpPaymentProviderQueryAdapter(baseUrl, hmacSecret, timeout);
    return adapter.isConfigured() ? adapter : PaymentProviderQueryPort.unknownOnly();
  }

  @Bean
  PaymentUnknownQueryJobScheduler paymentUnknownQueryJobScheduler(
      PaymentLifecycleService lifecycleService,
      PaymentProviderQueryPort providerQueryPort,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.payment.unknown-query-job.batch-size:50}") int batchSize,
      @Value("${alop.payment.unknown-query-job.lease-ms:50000}") long leaseMs) {
    return new PaymentUnknownQueryJobScheduler(
        lifecycleService,
        providerQueryPort,
        batchSize,
        lockClientProvider.getIfAvailable(),
        Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class PaymentUnknownQueryJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(PaymentUnknownQueryJobScheduler.class);
    private static final String LOCK_KEY = "job:unknown-query:payment-order-refund";
    private final PaymentLifecycleService lifecycleService;
    private final PaymentProviderQueryPort providerQueryPort;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "payment-unknown-" + UUID.randomUUID().toString().substring(0, 8);

    PaymentUnknownQueryJobScheduler(
        PaymentLifecycleService lifecycleService,
        PaymentProviderQueryPort providerQueryPort,
        int batchSize) {
      this(lifecycleService, providerQueryPort, batchSize, null, Duration.ofSeconds(50));
    }

    PaymentUnknownQueryJobScheduler(
        PaymentLifecycleService lifecycleService,
        PaymentProviderQueryPort providerQueryPort,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.lifecycleService = lifecycleService;
      this.providerQueryPort = providerQueryPort;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.payment.unknown-query-job.poll-delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping UNKNOWN payment/refund query cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("UNKNOWN payment/refund query distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int payments = lifecycleService.reconcileUnknownPayments(providerQueryPort, batchSize);
        if (fenceToken > 0L && lockClient != null && !lockClient.isFenceCurrent(LOCK_KEY, fenceToken)) {
          log.warn("Aborting UNKNOWN refund query batch: fenceToken={} superseded mid-cycle", fenceToken);
          return;
        }
        int refunds = lifecycleService.reconcileUnknownRefunds(providerQueryPort, batchSize);
        if (payments > 0 || refunds > 0) {
          log.info("Reconciled {} UNKNOWN payment(s) and {} UNKNOWN refund(s) (fenceToken={})",
              payments, refunds, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("UNKNOWN payment/refund reconciliation cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
