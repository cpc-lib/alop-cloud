package cc.ivera.alop.ap.infrastructure.config;

import cc.ivera.alop.ap.application.service.ApPayableService;
import cc.ivera.alop.ap.interfaces.mq.OwnerSettlementBatchApprovedConsumer;
import cc.ivera.alop.ap.interfaces.mq.SaleCommissionEligibleConsumer;
import cc.ivera.alop.ap.interfaces.mq.WithdrawSucceededConsumer;
import cc.ivera.alop.ap.interfaces.mq.WorkOrderApPayableConsumer;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Opt-in RabbitMQ consumer wiring for {@code sales.commission.eligible.v1}
 * and {@code operations.work_order.ap_payable_requested.v1} -> AP {@code payable}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.ap.consumer", name = "enabled", havingValue = "true")
public class ApMessagingConfiguration {

  @Bean("apEventsExchange")
  TopicExchange apEventsExchange(@Value("${alop.ap.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean("saleCommissionQueue")
  Queue saleCommissionQueue(
      @Value("${alop.ap.consumer.sale-commission-queue:alop-ap.sale-commission}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding saleCommissionBinding(
      @Qualifier("saleCommissionQueue") Queue saleCommissionQueue,
      @Qualifier("apEventsExchange") TopicExchange apEventsExchange) {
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

  @Bean("workOrderApPayableQueue")
  Queue workOrderApPayableQueue(
      @Value("${alop.ap.consumer.work-order-ap-payable-queue:alop-ap.work-order-ap-payable}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding workOrderApPayableBinding(
      @Qualifier("workOrderApPayableQueue") Queue workOrderApPayableQueue,
      @Qualifier("apEventsExchange") TopicExchange apEventsExchange) {
    return BindingBuilder.bind(workOrderApPayableQueue)
        .to(apEventsExchange)
        .with(WorkOrderApPayableConsumer.EVENT_TYPE);
  }

  @Bean
  WorkOrderApPayableConsumer workOrderApPayableConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      @Value("${alop.ap.worker-id:15}") long workerId,
      ObjectProvider<JdbcOutboxStore> outboxStoreProvider) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new WorkOrderApPayableConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC(),
        outboxStoreProvider.getIfAvailable());
  }

  @Bean("ownerSettlementApprovedQueue")
  Queue ownerSettlementApprovedQueue(
      @Value("${alop.ap.consumer.owner-settlement-approved-queue:alop-ap.owner-settlement-approved}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding ownerSettlementApprovedBinding(
      @Qualifier("ownerSettlementApprovedQueue") Queue ownerSettlementApprovedQueue,
      @Qualifier("apEventsExchange") TopicExchange apEventsExchange) {
    return BindingBuilder.bind(ownerSettlementApprovedQueue)
        .to(apEventsExchange)
        .with(OwnerSettlementBatchApprovedConsumer.EVENT_TYPE);
  }

  @Bean
  OwnerSettlementBatchApprovedConsumer ownerSettlementBatchApprovedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      @Value("${alop.ap.worker-id:15}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new OwnerSettlementBatchApprovedConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider, ids::nextId, Clock.systemUTC());
  }

  @Bean("withdrawSucceededQueue")
  Queue withdrawSucceededQueue(
      @Value("${alop.ap.consumer.withdraw-succeeded-queue:alop-ap.withdraw-succeeded}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding withdrawSucceededBinding(
      @Qualifier("withdrawSucceededQueue") Queue withdrawSucceededQueue,
      @Qualifier("apEventsExchange") TopicExchange apEventsExchange) {
    return BindingBuilder.bind(withdrawSucceededQueue)
        .to(apEventsExchange)
        .with(WithdrawSucceededConsumer.EVENT_TYPE);
  }

  @Bean
  WithdrawSucceededConsumer withdrawSucceededConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      ApPayableService apPayableService,
      @Value("${alop.ap.worker-id:15}") long workerId) {
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(workerId);
    return new WithdrawSucceededConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider, apPayableService);
  }
}
