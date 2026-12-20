package com.company.alop.ap.infrastructure.config;

import com.company.alop.ap.application.service.ApPayableService;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ApServiceConfiguration {

  @Bean
  ApPayableService apPayableService(
      DataSource dataSource, @Value("${alop.ap.worker-id:15}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new ApPayableService(dataSource, ids::nextId, Clock.systemUTC(), new JdbcAuditLogWriter(ids::nextId));
  }
}
