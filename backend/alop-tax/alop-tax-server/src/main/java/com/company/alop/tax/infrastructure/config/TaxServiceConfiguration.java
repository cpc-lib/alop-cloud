package com.company.alop.tax.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.tax.application.service.SaleTaxBundleService;
import com.company.alop.tax.application.service.TaxRuleService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.tax.infrastructure.persistence.mapper")
public class TaxServiceConfiguration {

  @Bean
  TaxRuleService taxRuleService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.tax.worker-id:34}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new TaxRuleService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), new JdbcAuditLogWriter(ids::nextId));
  }

  @Bean
  SaleTaxBundleService saleTaxBundleService(
      SqlSessionFactory sqlSessionFactory, @Value("${alop.tax.worker-id:34}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new SaleTaxBundleService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }
}
