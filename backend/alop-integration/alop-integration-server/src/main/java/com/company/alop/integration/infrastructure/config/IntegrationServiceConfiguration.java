package com.company.alop.integration.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.integration.application.service.IntegrationTaskService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class IntegrationServiceConfiguration {

  @Bean
  SnowflakeIdGenerator integrationIdGenerator(
      @Value("${alop.integration.worker-id:25}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  IntegrationTaskService integrationTaskService(DataSource dataSource, SnowflakeIdGenerator ids) {
    return new IntegrationTaskService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
