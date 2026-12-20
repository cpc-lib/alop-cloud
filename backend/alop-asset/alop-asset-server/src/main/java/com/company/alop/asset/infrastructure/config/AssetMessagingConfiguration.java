package com.company.alop.asset.infrastructure.config;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.interfaces.mq.SaleTitleTransferredConsumer;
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

/** Opt-in RabbitMQ consumer wiring for {@code sales.title.transferred.v1} -> {@code asset.resource.sold.v1}. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.asset.consumer", name = "enabled", havingValue = "true")
public class AssetMessagingConfiguration {

  @Bean
  TopicExchange assetConsumerExchange(@Value("${alop.asset.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue saleTitleTransferredQueue(
      @Value("${alop.asset.consumer.title-transferred-queue:alop-asset.title-transferred}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding saleTitleTransferredBinding(Queue saleTitleTransferredQueue, TopicExchange assetConsumerExchange) {
    return BindingBuilder.bind(saleTitleTransferredQueue)
        .to(assetConsumerExchange)
        .with("sales.title.transferred.v1");
  }

  @Bean
  SaleTitleTransferredConsumer saleTitleTransferredConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      InternalEventContext.Provider internalContextProvider,
      AssetHierarchyService hierarchyService,
      SnowflakeIdGenerator ids) {
    return new SaleTitleTransferredConsumer(
        dataSource, sqlSessionFactory, new JdbcInboxDeduplicator(ids), internalContextProvider, hierarchyService);
  }
}
