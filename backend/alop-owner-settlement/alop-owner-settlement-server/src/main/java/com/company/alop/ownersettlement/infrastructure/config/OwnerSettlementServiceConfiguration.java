package com.company.alop.ownersettlement.infrastructure.config;

import com.company.alop.ownersettlement.application.service.OwnerSettlementService;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OwnerSettlementServiceConfiguration {

  @Bean
  OwnerSettlementService ownerSettlementService(DataSource dataSource) {
    return new OwnerSettlementService(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }
}
