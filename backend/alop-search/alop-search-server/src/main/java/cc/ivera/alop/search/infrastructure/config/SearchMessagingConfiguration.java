package cc.ivera.alop.search.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.search.infrastructure.integration.SearchListingGateway;
import cc.ivera.alop.search.infrastructure.persistence.repository.MyBatisSearchDocumentRepository;
import cc.ivera.alop.search.interfaces.mq.SearchProjectionConsumer;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Opt-in RabbitMQ consumer wiring for {@code agreement.agreement.closed.v1},
 * {@code finance.collection.created.v1}, and {@code asset.resource.sold.v1}
 * projections into {@code alop_search.search_document}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.search.consumer", name = "enabled", havingValue = "true")
public class SearchMessagingConfiguration {

  @Bean
  TopicExchange searchEventsExchange(
      @Value("${alop.search.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue agreementClosedSearchQueue(
      @Value("${alop.search.consumer.agreement-closed-queue:alop-search.agreement-closed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding agreementClosedSearchBinding(
      @Qualifier("agreementClosedSearchQueue") Queue agreementClosedSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(agreementClosedSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.AGREEMENT_CLOSED_EVENT);
  }

  @Bean
  Queue collectionCreatedSearchQueue(
      @Value("${alop.search.consumer.collection-created-queue:alop-search.collection-created}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding collectionCreatedSearchBinding(
      @Qualifier("collectionCreatedSearchQueue") Queue collectionCreatedSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(collectionCreatedSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.COLLECTION_CREATED_EVENT);
  }

  @Bean
  Queue resourceSoldSearchQueue(
      @Value("${alop.search.consumer.resource-sold-queue:alop-search.resource-sold}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding resourceSoldSearchBinding(
      @Qualifier("resourceSoldSearchQueue") Queue resourceSoldSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(resourceSoldSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.RESOURCE_SOLD_EVENT);
  }

  @Bean
  Queue listingPublishedSearchQueue(
      @Value("${alop.search.consumer.listing-published-queue:alop-search.listing-published}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding listingPublishedSearchBinding(
      @Qualifier("listingPublishedSearchQueue") Queue listingPublishedSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(listingPublishedSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.LISTING_PUBLISHED_EVENT);
  }

  @Bean
  Queue listingOfflineSearchQueue(
      @Value("${alop.search.consumer.listing-offline-queue:alop-search.listing-offline}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding listingOfflineSearchBinding(
      @Qualifier("listingOfflineSearchQueue") Queue listingOfflineSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(listingOfflineSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.LISTING_OFFLINE_EVENT);
  }

  @Bean
  Queue prelistingPublishedSearchQueue(
      @Value("${alop.search.consumer.prelisting-published-queue:alop-search.prelisting-published}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding prelistingPublishedSearchBinding(
      @Qualifier("prelistingPublishedSearchQueue") Queue prelistingPublishedSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(prelistingPublishedSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.PRELISTING_PUBLISHED_EVENT);
  }

  @Bean
  Queue prelistingClosedSearchQueue(
      @Value("${alop.search.consumer.prelisting-closed-queue:alop-search.prelisting-closed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding prelistingClosedSearchBinding(
      @Qualifier("prelistingClosedSearchQueue") Queue prelistingClosedSearchQueue,
      TopicExchange searchEventsExchange) {
    return BindingBuilder.bind(prelistingClosedSearchQueue)
        .to(searchEventsExchange)
        .with(SearchProjectionConsumer.PRELISTING_CLOSED_EVENT);
  }

  @Bean
  SearchProjectionConsumer searchProjectionConsumer(
      DataSource dataSource,
      SnowflakeIdGenerator ids,
      MyBatisSearchDocumentRepository repository,
      InternalEventContext.Provider internalContextProvider,
      SearchListingGateway listingGateway) {
    return new SearchProjectionConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        repository,
        internalContextProvider,
        listingGateway);
  }
}
