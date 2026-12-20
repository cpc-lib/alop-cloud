package com.company.alop.notification.infrastructure.config;

import com.company.alop.notification.application.service.EmailDeliveryPort;
import com.company.alop.notification.application.service.SmsDeliveryPort;
import com.company.alop.notification.infrastructure.integration.HttpEmailDeliveryAdapter;
import com.company.alop.notification.infrastructure.integration.HttpSmsDeliveryAdapter;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Pluggable Spring wiring for SMS and Email delivery adapters (fail-closed when unconfigured). */
@Configuration(proxyBeanMethods = false)
public class NotificationProviderConfiguration {

  @Bean
  @ConditionalOnMissingBean(SmsDeliveryPort.class)
  SmsDeliveryPort smsDeliveryPort(
      @Value("${alop.notification.sms.endpoint:}") String endpoint,
      @Value("${alop.notification.sms.api-secret:}") String apiSecret,
      @Value("${alop.notification.sms.timeout:2s}") Duration timeout) {
    HttpSmsDeliveryAdapter adapter = new HttpSmsDeliveryAdapter(endpoint, apiSecret, timeout);
    return adapter.isConfigured() ? adapter : SmsDeliveryPort.unconfigured();
  }

  @Bean
  @ConditionalOnMissingBean(EmailDeliveryPort.class)
  EmailDeliveryPort emailDeliveryPort(
      @Value("${alop.notification.email.endpoint:}") String endpoint,
      @Value("${alop.notification.email.api-secret:}") String apiSecret,
      @Value("${alop.notification.email.from:}") String fromAddress,
      @Value("${alop.notification.email.timeout:2s}") Duration timeout) {
    HttpEmailDeliveryAdapter adapter = new HttpEmailDeliveryAdapter(endpoint, apiSecret, fromAddress, timeout);
    return adapter.isConfigured() ? adapter : EmailDeliveryPort.unconfigured();
  }
}
