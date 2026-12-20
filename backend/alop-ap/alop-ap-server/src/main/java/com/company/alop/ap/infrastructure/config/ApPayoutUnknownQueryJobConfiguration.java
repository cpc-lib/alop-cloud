package com.company.alop.ap.infrastructure.config;

import com.company.alop.ap.application.service.ApPayableService;
import com.company.alop.ap.application.service.ApPayoutQueryPort;
import com.company.alop.ap.infrastructure.integration.HttpApPayoutQueryAdapter;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Opt-in scheduled reconciler for {@code UNKNOWN} AP payout requests (defaults fail-closed {@code unknownOnly()}). */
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
      @Value("${alop.ap.unknown-query-job.batch-size:50}") int batchSize) {
    return new ApPayoutUnknownQueryScheduler(payableService, queryPort, batchSize);
  }

  static final class ApPayoutUnknownQueryScheduler {
    private static final Logger log = LoggerFactory.getLogger(ApPayoutUnknownQueryScheduler.class);
    private final ApPayableService payableService;
    private final ApPayoutQueryPort queryPort;
    private final int batchSize;

    ApPayoutUnknownQueryScheduler(
        ApPayableService payableService, ApPayoutQueryPort queryPort, int batchSize) {
      this.payableService = payableService;
      this.queryPort = queryPort;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.ap.unknown-query-job.delay-ms:60000}")
    void run() {
      try {
        int reconciled = payableService.reconcileUnknownPayouts(queryPort, batchSize);
        if (reconciled > 0) {
          log.info("Reconciled {} UNKNOWN AP payout requests", reconciled);
        }
      } catch (Exception ex) {
        log.warn("AP payout UNKNOWN reconciliation cycle failed: {}", ex.getMessage());
      }
    }
  }
}
