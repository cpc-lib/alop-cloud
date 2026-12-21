package com.company.alop.tenant.infrastructure.config;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.tenant.application.provisioning.TenantProvisioningCompletionService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy;
import com.company.alop.tenant.domain.repository.TenantRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantProvisioningRepository;
import com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableRabbit
@EnableConfigurationProperties(TenantProvisioningProperties.class)
public class TenantProvisioningConfiguration {
    @Bean
    TenantProvisioningPolicy tenantProvisioningPolicy(TenantProvisioningProperties properties) {
        return new TenantProvisioningPolicy(properties.getRouteType(), properties.getDatasourceKey(),
                properties.getRegion(), properties.getNamespacePrefix());
    }

    @Bean
    JdbcTenantProvisioningRepository tenantProvisioningRepository(
            DataSource dataSource,
            @Qualifier("tenantIdGenerator") LongSupplier ids) {
        return new JdbcTenantProvisioningRepository(dataSource, ids);
    }

    @Bean
    TenantProvisioningCompletionService tenantProvisioningCompletionService(
            TenantRepository tenantRepository,
            JdbcTenantProvisioningRepository provisioningRepository,
            TenantProvisioningPolicy policy, JdbcOutboxStore outboxStore,
            @Qualifier("tenantEventIdGenerator") LongSupplier eventIds,
            InternalEventContext.Provider provider) {
        return new TenantProvisioningCompletionService(tenantRepository, provisioningRepository,
                policy, outboxStore, eventIds, provider);
    }

    @Bean
    TenantProvisioningConsumer tenantProvisioningConsumer(DataSource dataSource,
            InternalEventContext.Provider provider, SnowflakeIdGenerator ids,
            TenantProvisioningCompletionService completionService,
            @Value("${alop.tenant.provisioning.group:alop-tenant.tenant-provisioning}") String group) {
        return new TenantProvisioningConsumer(dataSource, new JdbcInboxDeduplicator(ids), provider,
                completionService, group);
    }

    @Bean
    public Declarables tenantProvisioningTopology(
            @Value("${alop.tenant.provisioning.exchange:alop.events}") String exchange,
            @Value("${alop.tenant.provisioning.queue:alop-tenant.tenant-provisioning}") String queueName) {
        TopicExchange events = new TopicExchange(exchange, true, false);
        Queue quarantine = QueueBuilder.durable(queueName + ".quarantine").build();
        Queue outcomes = QueueBuilder.durable(queueName).deadLetterExchange("")
                .deadLetterRoutingKey(quarantine.getName()).build();
        Binding completed = new Binding(queueName, Binding.DestinationType.QUEUE, exchange,
                TenantProvisioningEventParser.COMPLETED, null);
        Binding failed = new Binding(queueName, Binding.DestinationType.QUEUE, exchange,
                TenantProvisioningEventParser.FAILED, null);
        return new Declarables(events, outcomes, quarantine, completed, failed);
    }
}
