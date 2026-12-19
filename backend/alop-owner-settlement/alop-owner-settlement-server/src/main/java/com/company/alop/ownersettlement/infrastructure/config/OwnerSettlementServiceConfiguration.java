package com.company.alop.ownersettlement.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.ownersettlement.application.service.OwnerSettlementService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OwnerSettlementServiceConfiguration {

  @Bean
  OwnerSettlementService ownerSettlementService(
      DataSource dataSource, @Value("${alop.owner-settlement.worker-id:31}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OwnerSettlementService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
