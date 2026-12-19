package com.company.alop.payment.infrastructure.config;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.payment.application.service.PaymentLifecycleService;
import com.company.alop.payment.application.service.PaymentService;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class PaymentServiceConfiguration {

  @Bean
  JdbcOutboxStore paymentOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  PaymentService paymentService(DataSource dataSource) {
    return new PaymentService(dataSource);
  }

  @Bean
  PaymentLifecycleService paymentLifecycleService(
      DataSource dataSource,
      JdbcOutboxStore outboxStore,
      ObjectProvider<InternalEventContext.Provider> internalContextProvider) {
    return new PaymentLifecycleService(
        dataSource,
        new AtomicLong(System.currentTimeMillis() * 1000L)::incrementAndGet,
        Clock.systemUTC(),
        outboxStore,
        internalContextProvider.getIfAvailable());
  }
}
