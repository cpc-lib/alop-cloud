package cc.ivera.alop.billing.infrastructure.config;

import cc.ivera.alop.billing.interfaces.mq.AgreementSignedConsumer;
import cc.ivera.alop.billing.interfaces.mq.SaleBillingRequestedConsumer;
import cc.ivera.alop.billing.interfaces.mq.WorkOrderBillRequestedConsumer;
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
 * Opt-in RabbitMQ consumer wiring for {@code agreement.agreement.signed.v1},
 * {@code sales.billing.requested.v1}, and {@code operations.work_order.bill_requested.v1}
 * into DRAFT {@code bill} rows.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.billing.consumer", name = "enabled", havingValue = "true")
public class BillingMessagingConfiguration {

  @Bean("billingEventsExchange")
  TopicExchange billingEventsExchange(@Value("${alop.billing.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean("agreementSignedQueue")
  Queue agreementSignedQueue(
      @Value("${alop.billing.consumer.agreement-signed-queue:alop-billing.agreement-signed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding agreementSignedBinding(
      @Qualifier("agreementSignedQueue") Queue agreementSignedQueue,
      @Qualifier("billingEventsExchange") TopicExchange billingEventsExchange) {
    return BindingBuilder.bind(agreementSignedQueue)
        .to(billingEventsExchange)
        .with("agreement.agreement.signed.v1");
  }

  @Bean
  AgreementSignedConsumer agreementSignedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new AgreementSignedConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider, ids::nextId);
  }

  @Bean("saleBillingRequestedQueue")
  Queue saleBillingRequestedQueue(
      @Value("${alop.billing.consumer.sale-billing-queue:alop-billing.sale-billing}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding saleBillingRequestedBinding(
      @Qualifier("saleBillingRequestedQueue") Queue saleBillingRequestedQueue,
      @Qualifier("billingEventsExchange") TopicExchange billingEventsExchange) {
    return BindingBuilder.bind(saleBillingRequestedQueue)
        .to(billingEventsExchange)
        .with("sales.billing.requested.v1");
  }

  @Bean
  SaleBillingRequestedConsumer saleBillingRequestedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new SaleBillingRequestedConsumer(
        dataSource, new JdbcInboxDeduplicator(ids), internalContextProvider, ids::nextId);
  }

  @Bean("workOrderBillRequestedQueue")
  Queue workOrderBillRequestedQueue(
      @Value("${alop.billing.consumer.work-order-bill-queue:alop-billing.work-order-bill-requested}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding workOrderBillRequestedBinding(
      @Qualifier("workOrderBillRequestedQueue") Queue workOrderBillRequestedQueue,
      @Qualifier("billingEventsExchange") TopicExchange billingEventsExchange) {
    return BindingBuilder.bind(workOrderBillRequestedQueue)
        .to(billingEventsExchange)
        .with(WorkOrderBillRequestedConsumer.EVENT_TYPE);
  }

  @Bean
  WorkOrderBillRequestedConsumer workOrderBillRequestedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids,
      ObjectProvider<JdbcOutboxStore> outboxStoreProvider) {
    return new WorkOrderBillRequestedConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC(),
        outboxStoreProvider.getIfAvailable());
  }
}
