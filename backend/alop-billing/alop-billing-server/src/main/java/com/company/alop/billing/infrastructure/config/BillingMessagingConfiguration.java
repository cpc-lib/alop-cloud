package com.company.alop.billing.infrastructure.config;

import com.company.alop.billing.interfaces.mq.AgreementSignedConsumer;
import com.company.alop.billing.interfaces.mq.SaleBillingRequestedConsumer;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Opt-in RabbitMQ consumer wiring for {@code agreement.agreement.signed.v1} -> DRAFT {@code bill}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.billing.consumer", name = "enabled", havingValue = "true")
public class BillingMessagingConfiguration {

  @Bean
  TopicExchange billingEventsExchange(@Value("${alop.billing.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue agreementSignedQueue(
      @Value("${alop.billing.consumer.agreement-signed-queue:alop-billing.agreement-signed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding agreementSignedBinding(Queue agreementSignedQueue, TopicExchange billingEventsExchange) {
    return BindingBuilder.bind(agreementSignedQueue)
        .to(billingEventsExchange)
        .with("agreement.agreement.signed.v1");
  }

  @Bean
  AgreementSignedConsumer agreementSignedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new AgreementSignedConsumer(
        dataSource, sqlSessionFactory, new JdbcInboxDeduplicator(ids), internalContextProvider, ids::nextId);
  }

  @Bean
  Queue saleBillingRequestedQueue(
      @Value("${alop.billing.consumer.sale-billing-queue:alop-billing.sale-billing}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding saleBillingRequestedBinding(Queue saleBillingRequestedQueue, TopicExchange billingEventsExchange) {
    return BindingBuilder.bind(saleBillingRequestedQueue)
        .to(billingEventsExchange)
        .with("sales.billing.requested.v1");
  }

  @Bean
  SaleBillingRequestedConsumer saleBillingRequestedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new SaleBillingRequestedConsumer(
        dataSource, sqlSessionFactory, new JdbcInboxDeduplicator(ids), internalContextProvider, ids::nextId);
  }
}
