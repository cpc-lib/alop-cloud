package com.company.alop.ap.infrastructure.config;

import com.company.alop.ap.interfaces.mq.SaleCommissionEligibleConsumer;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;

/** Opt-in RabbitMQ consumer wiring for {@code sales.commission.eligible.v1} -> AP {@code payable}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.ap.consumer", name = "enabled", havingValue = "true")
public class ApMessagingConfiguration {

  @Bean
  TopicExchange apEventsExchange(@Value("${alop.ap.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue saleCommissionQueue(
      @Value("${alop.ap.consumer.sale-commission-queue:alop-ap.sale-commission}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding saleCommissionBinding(Queue saleCommissionQueue, TopicExchange apEventsExchange) {
    return BindingBuilder.bind(saleCommissionQueue)
        .to(apEventsExchange)
        .with("sales.commission.eligible.v1");
  }

  @Bean
  SaleCommissionEligibleConsumer saleCommissionEligibleConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      @Value("${alop.ap.worker-id:15}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new SaleCommissionEligibleConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider, ids::nextId, Clock.systemUTC());
  }
}
