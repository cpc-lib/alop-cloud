package com.company.alop.infra.infrastructure.config;

import com.company.alop.infra.application.service.SystemInfraService;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class InfraServiceConfiguration {

  @Bean
  SystemInfraService systemInfraService(
      DataSource dataSource,
      @Value("${spring.application.name:alop-infra}") String serviceName,
      @Value("${spring.profiles.active:default}") String activeProfile) {
    return new SystemInfraService(dataSource, serviceName, activeProfile);
  }
}
