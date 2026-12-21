package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.interfaces.mq.BillIssuedConsumer;
import com.company.alop.finance.interfaces.mq.PaymentSucceededConsumer;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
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

/**
 * Opt-in RabbitMQ consumer wiring for {@code payment.payment.succeeded.v1} -> {@code collection_record}
 * and {@code billing.bill.issued.v1} -> {@code receivable}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.finance.consumer", name = "enabled", havingValue = "true")
public class FinanceMessagingConfiguration {

  @Bean
  TopicExchange financeEventsExchange(@Value("${alop.finance.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue paymentSucceededQueue(
      @Value("${alop.finance.consumer.payment-succeeded-queue:alop-finance.payment-succeeded}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding paymentSucceededBinding(Queue paymentSucceededQueue, TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(paymentSucceededQueue)
        .to(financeEventsExchange)
        .with("payment.payment.succeeded.v1");
  }

  @Bean
  Queue billIssuedQueue(
      @Value("${alop.finance.consumer.bill-issued-queue:alop-finance.bill-issued}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding billIssuedBinding(Queue billIssuedQueue, TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(billIssuedQueue)
        .to(financeEventsExchange)
        .with("billing.bill.issued.v1");
  }

  @Bean
  PaymentSucceededConsumer paymentSucceededConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore) {
    return new PaymentSucceededConsumer(
        dataSource,
        sqlSessionFactory,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC(),
        outboxStore);
  }

  @Bean
  BillIssuedConsumer billIssuedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new BillIssuedConsumer(
        dataSource,
        sqlSessionFactory,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC());
  }
}
