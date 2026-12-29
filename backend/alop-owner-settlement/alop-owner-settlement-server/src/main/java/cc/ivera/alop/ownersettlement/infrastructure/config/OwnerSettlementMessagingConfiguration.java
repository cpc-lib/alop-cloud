package cc.ivera.alop.ownersettlement.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.ownersettlement.interfaces.mq.ApPayoutCompletedConsumer;
import java.time.Clock;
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
 * Opt-in RabbitMQ consumer wiring for {@code ap.payout.completed.v1} ->
 * {@code owner_settlement_batch} ({@code APPROVED -> SETTLED}).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.owner-settlement.consumer", name = "enabled", havingValue = "true")
public class OwnerSettlementMessagingConfiguration {

  @Bean("ownerSettlementConsumerExchange")
  TopicExchange ownerSettlementConsumerExchange(
      @Value("${alop.owner-settlement.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean("apPayoutCompletedQueue")
  Queue apPayoutCompletedQueue(
      @Value("${alop.owner-settlement.consumer.ap-payout-completed-queue:alop-owner-settlement.ap-payout-completed}")
      String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding apPayoutCompletedBinding(
      @Qualifier("apPayoutCompletedQueue") Queue apPayoutCompletedQueue,
      @Qualifier("ownerSettlementConsumerExchange") TopicExchange ownerSettlementConsumerExchange) {
    return BindingBuilder.bind(apPayoutCompletedQueue)
        .to(ownerSettlementConsumerExchange)
        .with(ApPayoutCompletedConsumer.EVENT_TYPE);
  }

  @Bean
  ApPayoutCompletedConsumer apPayoutCompletedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      @Value("${alop.owner-settlement.worker-id:31}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new ApPayoutCompletedConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider, Clock.systemUTC());
  }
}
