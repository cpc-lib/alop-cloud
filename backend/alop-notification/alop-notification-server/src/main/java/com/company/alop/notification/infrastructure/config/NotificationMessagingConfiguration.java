package com.company.alop.notification.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.notification.application.service.NotificationDispatchService;
import com.company.alop.notification.interfaces.mq.BusinessEventNotificationConsumer;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Opt-in RabbitMQ consumer wiring for {@code agreement.agreement.signed.v1},
 * {@code billing.bill.issued.v1}, and {@code payment.payment.succeeded.v1}
 * into {@code alop_notification.notification_message}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.notification.consumer", name = "enabled", havingValue = "true")
public class NotificationMessagingConfiguration {

  @Bean
  TopicExchange notificationEventsExchange(
      @Value("${alop.notification.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean
  Queue agreementSignedNotificationQueue(
      @Value("${alop.notification.consumer.agreement-signed-queue:alop-notification.agreement-signed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding agreementSignedNotificationBinding(
      Queue agreementSignedNotificationQueue, TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(agreementSignedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.AGREEMENT_SIGNED_EVENT);
  }

  @Bean
  Queue billIssuedNotificationQueue(
      @Value("${alop.notification.consumer.bill-issued-queue:alop-notification.bill-issued}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding billIssuedNotificationBinding(
      Queue billIssuedNotificationQueue, TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(billIssuedNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.BILL_ISSUED_EVENT);
  }

  @Bean
  Queue paymentSucceededNotificationQueue(
      @Value("${alop.notification.consumer.payment-succeeded-queue:alop-notification.payment-succeeded}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding paymentSucceededNotificationBinding(
      Queue paymentSucceededNotificationQueue, TopicExchange notificationEventsExchange) {
    return BindingBuilder.bind(paymentSucceededNotificationQueue)
        .to(notificationEventsExchange)
        .with(BusinessEventNotificationConsumer.PAYMENT_SUCCEEDED_EVENT);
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
