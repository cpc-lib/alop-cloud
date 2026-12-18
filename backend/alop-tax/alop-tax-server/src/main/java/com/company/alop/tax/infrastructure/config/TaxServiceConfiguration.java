package com.company.alop.tax.infrastructure.config;

import com.company.alop.tax.application.service.TaxRuleService;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TaxServiceConfiguration {

  @Bean
  TaxRuleService taxRuleService(DataSource dataSource) {
    return new TaxRuleService(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }
}
