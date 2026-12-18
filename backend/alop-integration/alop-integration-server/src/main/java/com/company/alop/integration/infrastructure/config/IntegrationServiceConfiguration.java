package com.company.alop.integration.infrastructure.config;

import com.company.alop.integration.application.service.IntegrationTaskService;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class IntegrationServiceConfiguration {

  @Bean
  IntegrationTaskService integrationTaskService(DataSource dataSource) {
    return new IntegrationTaskService(dataSource);
  }
}
