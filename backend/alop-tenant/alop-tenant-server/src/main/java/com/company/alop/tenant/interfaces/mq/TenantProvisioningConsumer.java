package com.company.alop.tenant.interfaces.mq;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.mq.RabbitInboxDeliveryHandler;
import com.company.alop.tenant.application.provisioning.TenantProvisioningCompletionService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;
import java.io.IOException;
import javax.sql.DataSource;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/** Trusted internal consumer for IAM provisioning outcomes. */
public final class TenantProvisioningConsumer {
    private final TenantProvisioningEventParser rawValidator = new TenantProvisioningEventParser();
    private final RabbitInboxDeliveryHandler handler;
    private final InternalEventContext.Provider provider;
    private final TenantProvisioningCompletionService service;

    public TenantProvisioningConsumer(DataSource dataSource, JdbcInboxDeduplicator inbox,
            InternalEventContext.Provider provider, TenantProvisioningCompletionService service,
            String group) {
        this.provider = provider;
        this.service = service;
        handler = new RabbitInboxDeliveryHandler(dataSource, inbox,
                (db, event) -> { throw new IllegalStateException("Internal provisioning only"); },
                (db, event) -> { throw new IllegalStateException("Internal provisioning only"); }, group);
    }

    public boolean handle(Channel channel, Delivery delivery) throws IOException {
        try {
            rawValidator.validateRawJson(delivery.getBody());
        } catch (IllegalArgumentException invalid) {
            channel.basicNack(delivery.getEnvelope().getDeliveryTag(), false, false);
            return false;
        }
        return handler.handleInternal(channel, delivery, TenantProvisioningCompletionService.SERVICE,
                (db, event) -> provider.context(), service::handle);
    }

    @RabbitListener(queues = "${alop.tenant.provisioning.queue:alop-tenant.tenant-provisioning}",
            ackMode = "MANUAL")
    public void receive(Message message, Channel channel) throws IOException {
        var p = message.getMessageProperties();
        AMQP.BasicProperties properties = new AMQP.BasicProperties.Builder()
                .messageId(p.getMessageId()).type(p.getType()).headers(p.getHeaders()).build();
        handle(channel, new Delivery(new Envelope(p.getDeliveryTag(), p.isRedelivered(),
                p.getReceivedExchange(), p.getReceivedRoutingKey()), properties, message.getBody()));
    }

    public String subscribe(Channel channel, String queue) throws IOException {
        if (queue == null || queue.isBlank()) throw new IllegalArgumentException("Queue required");
        channel.basicQos(10);
        return channel.basicConsume(queue, false, (tag, delivery) -> handle(channel, delivery),
                tag -> { });
    }
}
