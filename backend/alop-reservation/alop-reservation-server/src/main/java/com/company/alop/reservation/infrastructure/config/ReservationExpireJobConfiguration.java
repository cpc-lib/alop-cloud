package com.company.alop.reservation.infrastructure.config;

import com.company.alop.reservation.application.service.ReservationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Opt-in lock-free scheduled job expiring overdue HELD reservations and releasing occupancy via CAS.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "alop.reservation.expire-job", name = "enabled", havingValue = "true")
public class ReservationExpireJobConfiguration {

  @Bean
  ReservationExpireJobScheduler reservationExpireJobScheduler(
      ReservationService reservationService,
      @Value("${alop.reservation.expire-job.batch-size:100}") int batchSize) {
    return new ReservationExpireJobScheduler(reservationService, batchSize);
  }

  static final class ReservationExpireJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReservationExpireJobScheduler.class);
    private final ReservationService reservationService;
    private final int batchSize;

    ReservationExpireJobScheduler(ReservationService reservationService, int batchSize) {
      this.reservationService = reservationService;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.reservation.expire-job.poll-delay-ms:30000}")
    void run() {
      try {
        int expired = reservationService.expireOverdueReservations(batchSize);
        if (expired > 0) {
          log.info("Expired {} overdue reservation(s)", expired);
        }
      } catch (Exception ex) {
        log.warn("Reservation expiry cycle failed: {}", ex.getMessage());
      }
    }
  }
}
