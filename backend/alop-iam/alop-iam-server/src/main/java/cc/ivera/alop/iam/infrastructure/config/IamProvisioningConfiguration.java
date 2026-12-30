package cc.ivera.alop.iam.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.iam.application.service.TenantProvisioningEventParser;
import cc.ivera.alop.iam.application.service.TenantProvisioningService;
import cc.ivera.alop.iam.infrastructure.persistence.repository.JdbcTenantProvisioningRepository;
import cc.ivera.alop.iam.interfaces.mq.TenantProvisioningConsumer;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableRabbit
public class IamProvisioningConfiguration {
    @Bean
    TenantProvisioningConsumer tenantProvisioningConsumer(DataSource dataSource,
            InternalEventContext.Provider provider,
            ObjectProvider<SnowflakeIdGenerator> iamIdGeneratorProvider,
            @Value("${alop.iam.worker-id:23}") long workerId,
            @Value("${alop.iam.provisioning.group:alop-iam.tenant-provisioning}") String group) {
        SnowflakeIdGenerator ids = iamIdGeneratorProvider.getIfAvailable(() -> new SnowflakeIdGenerator(workerId));
        TenantProvisioningService service = new TenantProvisioningService(
                new JdbcTenantProvisioningRepository(dataSource, ids::nextId),
                new JdbcOutboxStore(), ids::nextId, provider);
        return new TenantProvisioningConsumer(
                dataSource, new JdbcInboxDeduplicator(ids), provider, service, group);
    }

    @Bean
    public Declarables iamProvisioningTopology(
            @Value("${alop.iam.provisioning.exchange:alop.events}") String exchange,
            @Value("${alop.iam.provisioning.queue:alop-iam.tenant-provisioning}") String queueName) {
        TopicExchange events = new TopicExchange(exchange, true, false);
        Queue quarantine = QueueBuilder.durable(queueName + ".quarantine").build();
        Queue requests = QueueBuilder.durable(queueName).deadLetterExchange("")
                .deadLetterRoutingKey(quarantine.getName()).build();
        Binding binding = new Binding(queueName, Binding.DestinationType.QUEUE, exchange,
                TenantProvisioningEventParser.REQUESTED, null);
        return new Declarables(events, requests, quarantine, binding);
    }
}
