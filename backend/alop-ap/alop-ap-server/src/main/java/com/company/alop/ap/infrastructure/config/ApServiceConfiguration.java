package com.company.alop.ap.infrastructure.config;

import com.company.alop.ap.application.service.ApPayableService;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ApServiceConfiguration {

  @Bean
  ApPayableService apPayableService(DataSource dataSource) {
    return new ApPayableService(dataSource, new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet, Clock.systemUTC());
  }
}
