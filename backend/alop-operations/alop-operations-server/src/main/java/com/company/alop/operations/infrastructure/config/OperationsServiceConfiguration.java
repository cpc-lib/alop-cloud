package com.company.alop.operations.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.operations.application.service.OperationsWorkOrderService;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OperationsServiceConfiguration {

  @Bean
  OperationsWorkOrderService operationsWorkOrderService(
      DataSource dataSource, @Value("${alop.operations.worker-id:29}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OperationsWorkOrderService(dataSource, ids::nextId);
  }
}
