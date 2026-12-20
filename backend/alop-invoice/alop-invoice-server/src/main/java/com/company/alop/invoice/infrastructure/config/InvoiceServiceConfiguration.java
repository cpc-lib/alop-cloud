package com.company.alop.invoice.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.invoice.application.service.InvoiceService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.invoice.infrastructure.persistence.mapper")
public class InvoiceServiceConfiguration {

  @Bean
  SnowflakeIdGenerator invoiceIdGenerator(@Value("${alop.invoice.worker-id:26}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcAuditLogWriter invoiceAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  InvoiceService invoiceService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids, JdbcAuditLogWriter invoiceAuditLogWriter) {
    return new InvoiceService(sqlSessionFactory, ids::nextId, Clock.systemUTC(), invoiceAuditLogWriter);
  }
}
