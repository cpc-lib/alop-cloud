package com.company.alop.billing.infrastructure.config;

import com.company.alop.billing.application.service.BillingService;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BillingServiceConfiguration {

  @Bean
  JdbcOutboxStore billingOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  SnowflakeIdGenerator billingIdGenerator(@Value("${alop.billing.worker-id:18}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  BillingService billingService(
      DataSource dataSource,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    return new BillingService(
        dataSource, ids::nextId, Clock.systemUTC(), outboxStore, internalContextProvider.getIfAvailable());
  }
}
