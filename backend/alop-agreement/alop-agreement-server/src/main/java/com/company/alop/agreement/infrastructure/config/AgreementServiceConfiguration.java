package com.company.alop.agreement.infrastructure.config;

import com.company.alop.agreement.application.sale.SalePresaleService;
import com.company.alop.agreement.application.service.AgreementExtensionsService;
import com.company.alop.agreement.application.service.AgreementLifecycleService;
import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.agreement.infrastructure.persistence.mapper")
public class AgreementServiceConfiguration {

  @Bean
  JdbcOutboxStore agreementOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator agreementIdGenerator(@Value("${alop.agreement.worker-id:14}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcAuditLogWriter agreementAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  AgreementLifecycleService agreementLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      JdbcAuditLogWriter agreementAuditLogWriter) {
    return new AgreementLifecycleService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), outboxStore,
        internalContextProvider.getIfAvailable(), agreementAuditLogWriter);
  }

  @Bean
  AgreementExtensionsService agreementExtensionsService(
      SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new AgreementExtensionsService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  SalePresaleService salePresaleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcAuditLogWriter agreementAuditLogWriter,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    return new SalePresaleService(
        sqlSessionFactory, ids::nextId, Clock.systemUTC(), agreementAuditLogWriter,
        outboxStore, internalContextProvider.getIfAvailable());
  }
}
