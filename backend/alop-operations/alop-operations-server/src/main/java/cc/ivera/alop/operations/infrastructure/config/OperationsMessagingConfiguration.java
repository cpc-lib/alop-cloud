package cc.ivera.alop.operations.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.operations.interfaces.mq.WorkOrderBillingBackwriteConsumer;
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
 * Opt-in RabbitMQ consumer wiring for back-writing generated {@code bill_id} and
 * {@code ap_payable_id} into {@code alop_operations.work_order_charge}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.operations.consumer", name = "enabled", havingValue = "true")
public class OperationsMessagingConfiguration {

  @Bean("operationsConsumerEventsExchange")
  TopicExchange operationsConsumerEventsExchange(
      @Value("${alop.operations.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean("workOrderBillLinkedQueue")
  Queue workOrderBillLinkedQueue(
      @Value("${alop.operations.consumer.work-order-bill-linked-queue:alop-operations.work-order-bill-linked}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding workOrderBillLinkedBinding(
      @Qualifier("workOrderBillLinkedQueue") Queue workOrderBillLinkedQueue,
      @Qualifier("operationsConsumerEventsExchange") TopicExchange operationsConsumerEventsExchange) {
    return BindingBuilder.bind(workOrderBillLinkedQueue)
        .to(operationsConsumerEventsExchange)
        .with(WorkOrderBillingBackwriteConsumer.BILL_CREATED_EVENT);
  }

  @Bean("workOrderApLinkedQueue")
  Queue workOrderApLinkedQueue(
      @Value("${alop.operations.consumer.work-order-ap-linked-queue:alop-operations.work-order-ap-linked}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding workOrderApLinkedBinding(
      @Qualifier("workOrderApLinkedQueue") Queue workOrderApLinkedQueue,
      @Qualifier("operationsConsumerEventsExchange") TopicExchange operationsConsumerEventsExchange) {
    return BindingBuilder.bind(workOrderApLinkedQueue)
        .to(operationsConsumerEventsExchange)
        .with(WorkOrderBillingBackwriteConsumer.AP_PAYABLE_CREATED_EVENT);
  }

  @Bean
  WorkOrderBillingBackwriteConsumer workOrderBillingBackwriteConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator operationsIdGenerator) {
    return new WorkOrderBillingBackwriteConsumer(
        dataSource,
        new JdbcInboxDeduplicator(operationsIdGenerator),
        internalContextProvider,
        Clock.systemUTC());
  }
}
