package cc.ivera.alop.reservation.infrastructure.config;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.reservation.application.service.ReservationService;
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
 * Opt-in lock-free scheduled job expiring overdue HELD reservations and releasing occupancy via CAS.
 * Uses a non-blocking {@link DistributedLockClient} lease when available to avoid multi-replica
 * scan contention.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.reservation.expire-job", name = "enabled", havingValue = "true")
public class ReservationExpireJobConfiguration {

  @Bean
  ReservationExpireJobScheduler reservationExpireJobScheduler(
      ReservationService reservationService,
      ObjectProvider<DistributedLockClient> lockClientProvider,
      @Value("${alop.reservation.expire-job.batch-size:100}") int batchSize,
      @Value("${alop.reservation.expire-job.lease-ms:25000}") long leaseMs) {
    return new ReservationExpireJobScheduler(
        reservationService,
        batchSize,
        lockClientProvider.getIfAvailable(),
        Duration.ofMillis(Math.max(1000L, leaseMs)));
  }

  static final class ReservationExpireJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReservationExpireJobScheduler.class);
    private static final String LOCK_KEY = "job:expire:reservation";
    private final ReservationService reservationService;
    private final int batchSize;
    private final DistributedLockClient lockClient;
    private final Duration leaseDuration;
    private final String ownerPrefix = "resv-expire-" + UUID.randomUUID().toString().substring(0, 8);

    ReservationExpireJobScheduler(ReservationService reservationService, int batchSize) {
      this(reservationService, batchSize, null, Duration.ofSeconds(25));
    }

    ReservationExpireJobScheduler(
        ReservationService reservationService,
        int batchSize,
        DistributedLockClient lockClient,
        Duration leaseDuration) {
      this.reservationService = reservationService;
      this.batchSize = batchSize;
      this.lockClient = lockClient;
      this.leaseDuration = leaseDuration == null ? Duration.ofSeconds(25) : leaseDuration;
    }

    @Scheduled(fixedDelayString = "${alop.reservation.expire-job.poll-delay-ms:30000}")
    void run() {
      if (lockClient != null) {
        try {
          boolean ran = lockClient.runIfAcquiredFenced(
              LOCK_KEY, ownerPrefix + "-" + UUID.randomUUID(), leaseDuration, this::executeOnce);
          if (!ran) {
            log.debug("Skipping reservation expiry cycle: lease held or fence superseded");
          }
        } catch (Exception ex) {
          log.warn("Reservation expiry distributed lease check failed (skipping cycle): {}", ex.getMessage());
        }
        return;
      }
      executeOnce(0L);
    }

    private void executeOnce(long fenceToken) {
      try {
        int expired = reservationService.expireOverdueReservations(batchSize);
        if (expired > 0) {
          log.info("Expired {} overdue reservation(s) (fenceToken={})", expired, fenceToken);
        }
      } catch (Exception ex) {
        log.warn("Reservation expiry cycle failed (fenceToken={}): {}", fenceToken, ex.getMessage());
      }
    }
  }
}
