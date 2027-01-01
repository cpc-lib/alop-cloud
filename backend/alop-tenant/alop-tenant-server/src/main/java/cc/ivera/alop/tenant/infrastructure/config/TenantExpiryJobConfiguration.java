package cc.ivera.alop.tenant.infrastructure.config;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.tenant.application.service.TenantExpiryService;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import javax.sql.DataSource;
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
 * Opt-in lock-free scheduled job transitioning overdue {@code ACTIVE} tenants to {@code EXPIRED}.
 * Uses a non-blocking {@link DistributedLockClient} lease when available to avoid multi-replica
 * scan contention.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.tenant.expiry-job", name = "enabled", havingValue = "true")
public class TenantExpiryJobConfiguration {

  @Bean
  TenantExpiryService tenantExpiryService(DataSource dataSource) {
    return new TenantExpiryService(dataSource, Clock.systemUTC());
  }

  @Bean
  TenantExpiryJobScheduler tenantExpiryJobScheduler(
      TenantExpiryService expiryService,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.tenant.expiry-job.batch-size:100}") int batchSize,
      @Value("${alop.tenant.expiry-job.lease-ms:50000}") long leaseMs) {
    return new TenantExpiryJobScheduler(
        expiryService,
        batchSize,
        lockClientProvider.getIfAvailable(),
        Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class TenantExpiryJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(TenantExpiryJobScheduler.class);
    private static final String LOCK_KEY = "job:expire:tenant";
    private final TenantExpiryService expiryService;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "tenant-expire-" + UUID.randomUUID().toString().substring(0, 8);

    TenantExpiryJobScheduler(TenantExpiryService expiryService, int batchSize) {
      this(expiryService, batchSize, null, Duration.ofSeconds(50));
    }

    TenantExpiryJobScheduler(
        TenantExpiryService expiryService,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.expiryService = expiryService;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(50) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.tenant.expiry-job.poll-delay-ms:60000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping tenant expiry cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Tenant expiry distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int expired = expiryService.expireOverdueTenants(batchSize);
        if (expired > 0) {
          log.info("Transitioned {} overdue tenant(s) to EXPIRED (fenceToken={})", expired, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Tenant expiry job cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
