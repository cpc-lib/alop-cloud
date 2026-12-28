package cc.ivera.alop.finance.infrastructure.config;

import cc.ivera.alop.finance.interfaces.mq.BillIssuedConsumer;
import cc.ivera.alop.finance.interfaces.mq.InvoiceQuotaEventConsumer;
import cc.ivera.alop.finance.interfaces.mq.PaymentSucceededConsumer;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Opt-in RabbitMQ consumer wiring for {@code payment.payment.succeeded.v1} -> {@code collection_record},
 * {@code billing.bill.issued.v1} -> {@code receivable}, and invoice lifecycle events ->
 * {@code invoice_quota_reservation}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.finance.consumer", name = "enabled", havingValue = "true")
public class FinanceMessagingConfiguration {

  @Bean("financeEventsExchange")
  TopicExchange financeEventsExchange(@Value("${alop.finance.consumer.exchange:alop.events}") String exchange) {
    return new TopicExchange(exchange, true, false);
  }

  @Bean("paymentSucceededQueue")
  Queue paymentSucceededQueue(
      @Value("${alop.finance.consumer.payment-succeeded-queue:alop-finance.payment-succeeded}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding paymentSucceededBinding(
      @Qualifier("paymentSucceededQueue") Queue paymentSucceededQueue,
      @Qualifier("financeEventsExchange") TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(paymentSucceededQueue)
        .to(financeEventsExchange)
        .with("payment.payment.succeeded.v1");
  }

  @Bean("billIssuedQueue")
  Queue billIssuedQueue(
      @Value("${alop.finance.consumer.bill-issued-queue:alop-finance.bill-issued}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding billIssuedBinding(
      @Qualifier("billIssuedQueue") Queue billIssuedQueue,
      @Qualifier("financeEventsExchange") TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(billIssuedQueue)
        .to(financeEventsExchange)
        .with("billing.bill.issued.v1");
  }

  @Bean("invoiceAppSubmittedQuotaQueue")
  Queue invoiceAppSubmittedQuotaQueue(
      @Value("${alop.finance.consumer.invoice-app-submitted-queue:alop-finance.invoice-app-submitted}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding invoiceAppSubmittedQuotaBinding(
      @Qualifier("invoiceAppSubmittedQuotaQueue") Queue invoiceAppSubmittedQuotaQueue,
      @Qualifier("financeEventsExchange") TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(invoiceAppSubmittedQuotaQueue)
        .to(financeEventsExchange)
        .with(InvoiceQuotaEventConsumer.EVENT_APP_SUBMITTED);
  }

  @Bean("invoiceIssuedQuotaQueue")
  Queue invoiceIssuedQuotaQueue(
      @Value("${alop.finance.consumer.invoice-issued-queue:alop-finance.invoice-issued}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding invoiceIssuedQuotaBinding(
      @Qualifier("invoiceIssuedQuotaQueue") Queue invoiceIssuedQuotaQueue,
      @Qualifier("financeEventsExchange") TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(invoiceIssuedQuotaQueue)
        .to(financeEventsExchange)
        .with(InvoiceQuotaEventConsumer.EVENT_INVOICE_ISSUED);
  }

  @Bean("invoiceRedFlushedQuotaQueue")
  Queue invoiceRedFlushedQuotaQueue(
      @Value("${alop.finance.consumer.invoice-red-flushed-queue:alop-finance.invoice-red-flushed}") String queueName) {
    return new Queue(queueName, true);
  }

  @Bean
  Binding invoiceRedFlushedQuotaBinding(
      @Qualifier("invoiceRedFlushedQuotaQueue") Queue invoiceRedFlushedQuotaQueue,
      @Qualifier("financeEventsExchange") TopicExchange financeEventsExchange) {
    return BindingBuilder.bind(invoiceRedFlushedQuotaQueue)
        .to(financeEventsExchange)
        .with(InvoiceQuotaEventConsumer.EVENT_INVOICE_RED_FLUSHED);
  }

  @Bean
  PaymentSucceededConsumer paymentSucceededConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids,
      JdbcOutboxStore outboxStore) {
    return new PaymentSucceededConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC(),
        outboxStore);
  }

  @Bean
  BillIssuedConsumer billIssuedConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new BillIssuedConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC());
  }

  @Bean
  InvoiceQuotaEventConsumer invoiceQuotaEventConsumer(
      DataSource dataSource,
      InternalEventContext.Provider internalContextProvider,
      SnowflakeIdGenerator ids) {
    return new InvoiceQuotaEventConsumer(
        dataSource,
        new JdbcInboxDeduplicator(ids),
        internalContextProvider,
        ids::nextId,
        Clock.systemUTC());
  }
}
