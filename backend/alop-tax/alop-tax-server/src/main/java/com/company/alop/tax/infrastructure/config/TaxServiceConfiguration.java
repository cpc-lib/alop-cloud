package com.company.alop.tax.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.tax.application.service.SaleTaxBundleService;
import com.company.alop.tax.application.service.TaxRuleService;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TaxServiceConfiguration {

  @Bean
  TaxRuleService taxRuleService(
      DataSource dataSource, @Value("${alop.tax.worker-id:34}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new TaxRuleService(dataSource, ids::nextId, Clock.systemUTC(), new JdbcAuditLogWriter(ids::nextId));
  }

  @Bean
  SaleTaxBundleService saleTaxBundleService(
      DataSource dataSource, @Value("${alop.tax.worker-id:34}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new SaleTaxBundleService(dataSource, ids::nextId, Clock.systemUTC());
  }
}
