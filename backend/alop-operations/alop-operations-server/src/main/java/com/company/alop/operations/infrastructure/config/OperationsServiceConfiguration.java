package com.company.alop.operations.infrastructure.config;

import com.company.alop.operations.application.service.OperationsWorkOrderService;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OperationsServiceConfiguration {

  @Bean
  OperationsWorkOrderService operationsWorkOrderService(DataSource dataSource) {
    return new OperationsWorkOrderService(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet);
  }
}
