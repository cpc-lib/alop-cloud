package com.company.alop.billing.infrastructure.config;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BillingServiceConfiguration {

  @Bean
  SnowflakeIdGenerator billingIdGenerator(@Value("${alop.billing.worker-id:18}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  BillingService billingService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new BillingService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
