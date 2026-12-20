package com.company.alop.payment.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.payment.application.service.PaymentLifecycleService;
import com.company.alop.payment.application.service.PaymentService;
import java.time.Clock;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("com.company.alop.payment.infrastructure.persistence.mapper")
public class PaymentServiceConfiguration {

  @Bean
  JdbcOutboxStore paymentOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator paymentIdGenerator(@Value("${alop.payment.worker-id:11}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  PaymentService paymentService(SqlSessionFactory sqlSessionFactory, SnowflakeIdGenerator ids) {
    return new PaymentService(sqlSessionFactory, ids::nextId, Clock.systemUTC());
  }

  @Bean
  JdbcAuditLogWriter paymentAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  PaymentLifecycleService paymentLifecycleService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider,
      JdbcAuditLogWriter paymentAuditLogWriter) {
    return new PaymentLifecycleService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        outboxStore,
        internalContextProvider.getIfAvailable(),
        paymentAuditLogWriter);
  }
}
