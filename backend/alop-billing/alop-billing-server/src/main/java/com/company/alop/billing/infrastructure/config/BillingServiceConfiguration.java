package com.company.alop.billing.infrastructure.config;

import com.company.alop.billing.application.service.BillingService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BillingServiceConfiguration {

  @Bean
  BillingService billingService(DataSource dataSource) {
    return new BillingService(dataSource);
  }
}
