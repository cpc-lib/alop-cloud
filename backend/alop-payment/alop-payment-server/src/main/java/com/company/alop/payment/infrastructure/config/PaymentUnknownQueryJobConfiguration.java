package com.company.alop.payment.infrastructure.config;

import com.company.alop.payment.application.service.PaymentLifecycleService;
import com.company.alop.payment.application.service.PaymentProviderQueryPort;
import com.company.alop.payment.infrastructure.integration.HttpPaymentProviderQueryAdapter;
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

/**
 * Opt-in lock-free scheduled jobs actively reconciling {@code UNKNOWN} payments and refunds
 * via {@link PaymentProviderQueryPort} without blind retries or forced success.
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
      @Value("${alop.payment.unknown-query-job.batch-size:50}") int batchSize) {
    return new PaymentUnknownQueryJobScheduler(lifecycleService, providerQueryPort, batchSize);
  }

  static final class PaymentUnknownQueryJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(PaymentUnknownQueryJobScheduler.class);
    private final PaymentLifecycleService lifecycleService;
    private final PaymentProviderQueryPort providerQueryPort;
    private final int batchSize;

    PaymentUnknownQueryJobScheduler(
        PaymentLifecycleService lifecycleService,
        PaymentProviderQueryPort providerQueryPort,
        int batchSize) {
      this.lifecycleService = lifecycleService;
      this.providerQueryPort = providerQueryPort;
      this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${alop.payment.unknown-query-job.poll-delay-ms:60000}")
    void run() {
      try {
        int payments = lifecycleService.reconcileUnknownPayments(providerQueryPort, batchSize);
        int refunds = lifecycleService.reconcileUnknownRefunds(providerQueryPort, batchSize);
        if (payments > 0 || refunds > 0) {
          log.info("Reconciled {} UNKNOWN payment(s) and {} UNKNOWN refund(s)", payments, refunds);
        }
      } catch (Exception ex) {
        log.warn("UNKNOWN payment/refund reconciliation cycle failed: {}", ex.getMessage());
      }
    }
  }
}
