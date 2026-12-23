package com.company.alop.agreement.infrastructure.config;

import com.company.alop.agreement.infrastructure.mq.AgreementInboxEventHandler;
import com.company.alop.agreement.interfaces.mq.AgreementEventConsumer;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Opt-in RabbitMQ consumer wiring for agreement inbound events. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.agreement.consumer", name = "enabled", havingValue = "true")
public class AgreementMessagingConfiguration {

  @Bean
  TopicExchange agreementInboundExchange(
      @Value("${alop.agreement.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue agreementInboundQueue(
      @Value("${alop.agreement.consumer.inbound-queue:alop-agreement.inbound-events}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding financeCollectionBinding(Queue agreementInboundQueue, TopicExchange agreementInboundExchange) {
    return BindingBuilder.bind(agreementInboundQueue).to(agreementInboundExchange)
        .with("finance.collection.created.v1");
  }

  @Bean
  Binding assetResourceSoldBinding(Queue agreementInboundQueue, TopicExchange agreementInboundExchange) {
    return BindingBuilder.bind(agreementInboundQueue).to(agreementInboundExchange)
        .with("asset.resource.sold.v1");
  }

  @Bean
  AgreementInboxEventHandler agreementInboxEventHandler(
      DataSource dataSource,
      SnowflakeIdGenerator ids,
      org.springframework.beans.factory.ObjectProvider<InternalEventContext.Provider> provider) {
    return new AgreementInboxEventHandler(
        dataSource, new JdbcInboxDeduplicator(ids), provider.getIfAvailable());
  }

  @Bean
  AgreementEventConsumer agreementEventConsumer(AgreementInboxEventHandler handler) {
    return new AgreementEventConsumer(handler);
  }
}
