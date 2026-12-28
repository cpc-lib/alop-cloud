package cc.ivera.alop.notification.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.notification.application.service.NotificationDispatchService;
import cc.ivera.alop.notification.interfaces.mq.BusinessEventNotificationConsumer;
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
 * Opt-in RabbitMQ consumer wiring for {@code agreement.agreement.signed.v1},
 * {@code billing.bill.issued.v1}, {@code payment.payment.succeeded.v1},
 * {@code operations.work_order.quoted.v1}, and {@code operations.work_order.completed.v1}
 * into {@code alop_notification.notification_message}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.notification.consumer", name = "enabled", havingValue = "true")
public class NotificationMessagingConfiguration {

  @Bean("notificationEventsExchange")
  TopicExchange notificationEventsExchange(
      @Value("${alop.notification.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean("agreementSignedNotificationQueue")
  Queue agreementSignedNotificationQueue(
      @Value("${alop.notification.consumer.agreement-signed-queue:alop-notification.agreement-signed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding agreementSignedNotificationBinding(
      @Qualifier("agreementSignedNotificationQueue") Queue agreementSignedNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(agreementSignedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.AGREEMENT_SIGNED_EVENT);
  }

  @Bean("billIssuedNotificationQueue")
  Queue billIssuedNotificationQueue(
      @Value("${alop.notification.consumer.bill-issued-queue:alop-notification.bill-issued}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding billIssuedNotificationBinding(
      @Qualifier("billIssuedNotificationQueue") Queue billIssuedNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(billIssuedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.BILL_ISSUED_EVENT);
  }

  @Bean("paymentSucceededNotificationQueue")
  Queue paymentSucceededNotificationQueue(
      @Value("${alop.notification.consumer.payment-succeeded-queue:alop-notification.payment-succeeded}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding paymentSucceededNotificationBinding(
      @Qualifier("paymentSucceededNotificationQueue") Queue paymentSucceededNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(paymentSucceededNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.PAYMENT_SUCCEEDED_EVENT);
  }

  @Bean("workOrderQuotedNotificationQueue")
  Queue workOrderQuotedNotificationQueue(
      @Value("${alop.notification.consumer.work-order-quoted-queue:alop-notification.work-order-quoted}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding workOrderQuotedNotificationBinding(
      @Qualifier("workOrderQuotedNotificationQueue") Queue workOrderQuotedNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(workOrderQuotedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.WORK_ORDER_QUOTED_EVENT);
  }

  @Bean("workOrderCompletedNotificationQueue")
  Queue workOrderCompletedNotificationQueue(
      @Value("${alop.notification.consumer.work-order-completed-queue:alop-notification.work-order-completed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding workOrderCompletedNotificationBinding(
      @Qualifier("workOrderCompletedNotificationQueue") Queue workOrderCompletedNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(workOrderCompletedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.WORK_ORDER_COMPLETED_EVENT);
  }

  @Bean("invoiceIssuedNotificationQueue")
  Queue invoiceIssuedNotificationQueue(
      @Value("${alop.notification.consumer.invoice-issued-queue:alop-notification.invoice-issued}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding invoiceIssuedNotificationBinding(
      @Qualifier("invoiceIssuedNotificationQueue") Queue invoiceIssuedNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(invoiceIssuedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.INVOICE_ISSUED_EVENT);
  }

  @Bean("invoiceRedFlushedNotificationQueue")
  Queue invoiceRedFlushedNotificationQueue(
      @Value("${alop.notification.consumer.invoice-red-flushed-queue:alop-notification.invoice-red-flushed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding invoiceRedFlushedNotificationBinding(
      @Qualifier("invoiceRedFlushedNotificationQueue") Queue invoiceRedFlushedNotificationQueue,
      @Qualifier("notificationEventsExchange") TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(invoiceRedFlushedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.INVOICE_RED_FLUSHED_EVENT);
  }

  @Bean
  BusinessEventNotificationConsumer businessEventNotificationConsumer(
      DataSource dataSource,
      NotificationDispatchService dispatchService,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new BusinessEventNotificationConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        dispatchService,
        internalContextProvider,
        ids::nextId);
  }
}
