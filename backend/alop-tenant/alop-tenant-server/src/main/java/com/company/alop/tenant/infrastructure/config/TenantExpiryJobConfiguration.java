package com.company.alop.tenant.infrastructure.config;

import com.company.alop.tenant.application.service.TenantExpiryService;
import java.time.Clock;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in lock-free scheduled job transitioning overdue {@code ACTIVE} tenants to {@code EXPIRED}. */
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
      @Value("${alop.tenant.expiry-job.batch-size:100}") int batchSize) {
    return new TenantExpiryJobScheduler(expiryService, batchSize);
  }

  static final class TenantExpiryJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(TenantExpiryJobScheduler.class);
    private final TenantExpiryService expiryService;
    private final int batchSize;

    TenantExpiryJobScheduler(TenantExpiryService expiryService, int batchSize) {
      this.expiryService = expiryService;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.tenant.expiry-job.poll-delay-ms:60000}")
    void run() {
      try {
        int expired = expiryService.expireOverdueTenants(batchSize);
        if (expired > 0) {
          log.info("Transitioned {} overdue tenant(s) to EXPIRED", expired);
        }
      } catch (Exception ex) {
        log.warn("Tenant expiry job cycle failed: {}", ex.getMessage());
      }
    }
  }
}
