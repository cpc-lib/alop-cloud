package com.company.alop.infra.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.infra.application.service.SystemInfraService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class InfraServiceConfiguration {

  @Bean
  SnowflakeIdGenerator infraIdGenerator(@Value("${alop.infra.worker-id:24}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  SystemInfraService systemInfraService(
      DataSource dataSource,
      SnowflakeIdGenerator ids,
      @Value("${spring.application.name:alop-infra}") String serviceName,
      @Value("${spring.profiles.active:default}") String activeProfile) {
    return new SystemInfraService(dataSource, ids::nextId, Clock.systemUTC(), serviceName, activeProfile);
  }
}
