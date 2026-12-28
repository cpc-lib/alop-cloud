package cc.ivera.alop.asset.infrastructure.config;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.interfaces.mq.PrelistingClosedConsumer;
import cc.ivera.alop.asset.interfaces.mq.PrelistingPublishedConsumer;
import cc.ivera.alop.asset.interfaces.mq.SaleTitleTransferredConsumer;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Qualifier;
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
  Binding saleTitleTransferredBinding(
      @Qualifier("saleTitleTransferredQueue") Queue saleTitleTransferredQueue,
      @Qualifier("assetConsumerExchange") TopicExchange assetConsumerExchange) {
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

  @Bean
  Queue prelistingPublishedAssetQueue(
      @Value("${alop.asset.consumer.prelisting-published-queue:alop-asset.prelisting-published}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding prelistingPublishedAssetBinding(
      @Qualifier("prelistingPublishedAssetQueue") Queue prelistingPublishedAssetQueue,
      @Qualifier("assetConsumerExchange") TopicExchange assetConsumerExchange) {
    return BindingBuilder.bind(prelistingPublishedAssetQueue)
        .to(assetConsumerExchange)
        .with(PrelistingPublishedConsumer.EVENT_TYPE);
  }

  @Bean
  PrelistingPublishedConsumer prelistingPublishedConsumer(
      DataSource dataSource,
      SqlSessionFactory sqlSessionFactory,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new PrelistingPublishedConsumer(
        dataSource, sqlSessionFactory, new JdbcInboxDeduplicator(ids), internalContextProvider);
  }

  @Bean
  Queue prelistingClosedAssetQueue(
      @Value("${alop.asset.consumer.prelisting-closed-queue:alop-asset.prelisting-closed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding prelistingClosedAssetBinding(
      @Qualifier("prelistingClosedAssetQueue") Queue prelistingClosedAssetQueue,
      @Qualifier("assetConsumerExchange") TopicExchange assetConsumerExchange) {
    return BindingBuilder.bind(prelistingClosedAssetQueue)
        .to(assetConsumerExchange)
        .with(PrelistingClosedConsumer.EVENT_TYPE);
  }

  @Bean
  PrelistingClosedConsumer prelistingClosedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new PrelistingClosedConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider);
  }
}
