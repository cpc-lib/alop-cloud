package com.company.alop.agreement.interfaces.mq;

import com.company.alop.agreement.infrastructure.mq.AgreementInboxEventHandler;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/** Manual-ack RabbitMQ consumer delegating to the idempotent agreement inbox handler. */
public class AgreementEventConsumer {

  private static final Logger log = LoggerFactory.getLogger(AgreementEventConsumer.class);

  private final AgreementInboxEventHandler handler;

  public AgreementEventConsumer(AgreementInboxEventHandler handler) {
    this.handler = Objects.requireNonNull(handler, "handler must not be null");
  }

  @RabbitListener(
      queues = "${alop.agreement.consumer.inbound-queue:alop-agreement.inbound-events}",
      ackMode = "MANUAL")
  public void onMessage(Message message, Channel channel) throws IOException {
    long tag = message.getMessageProperties().getDeliveryTag();
    try {
      processPayload(new String(message.getBody(), StandardCharsets.UTF_8));
      channel.basicAck(tag, false);
    } catch (IllegalArgumentException ex) {
      log.warn("Rejecting malformed agreement inbound event: {}", ex.getMessage());
      channel.basicNack(tag, false, false);
    } catch (SQLException | RuntimeException ex) {
      log.warn("Requeueing agreement inbound event after transient failure: {}", ex.getMessage());
      channel.basicNack(tag, false, true);
    }
  }

  public boolean processPayload(String payloadJson) throws SQLException {
    return handler.handle(payloadJson);
  }
}
