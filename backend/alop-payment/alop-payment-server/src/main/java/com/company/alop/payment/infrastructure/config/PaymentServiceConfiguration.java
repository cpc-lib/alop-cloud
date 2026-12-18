package com.company.alop.payment.infrastructure.config;

import com.company.alop.payment.application.service.PaymentLifecycleService;
import com.company.alop.payment.application.service.PaymentService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class PaymentServiceConfiguration {

  @Bean
  PaymentService paymentService(DataSource dataSource) {
    return new PaymentService(dataSource);
  }

  @Bean
  PaymentLifecycleService paymentLifecycleService(DataSource dataSource) {
    return new PaymentLifecycleService(dataSource);
  }
}
