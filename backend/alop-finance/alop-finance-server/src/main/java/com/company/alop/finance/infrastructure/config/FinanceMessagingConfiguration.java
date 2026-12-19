package com.company.alop.finance.infrastructure.config;

import com.company.alop.finance.interfaces.mq.PaymentSucceededConsumer;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Opt-in RabbitMQ consumer wiring for {@code payment.payment.succeeded.v1} -> {@code collection_record}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.finance.consumer", name = "enabled", havingValue = "true")
public class FinanceMessagingConfiguration {

  @Bean
  TopicExchange financeEventsExchange() {
    return new TopicExchange("alop.events", true, false);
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
  PaymentSucceededConsumer paymentSucceededConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      @Value("${alop.finance.worker-id:12}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new PaymentSucceededConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC());
  }
}
