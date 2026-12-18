package com.company.alop.tenant.provisioning;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.messaging.InternalEventContextAutoConfiguration;
import com.company.alop.tenant.application.provisioning.TenantProvisioningCompletionService;
import com.company.alop.tenant.application.provisioning.TenantProvisioningEventParser;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy;
import com.company.alop.tenant.infrastructure.config.TenantCreateConfiguration;
import com.company.alop.tenant.infrastructure.config.TenantProvisioningConfiguration;
import com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer;
import com.rabbitmq.client.Channel;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class TenantProvisioningConfigurationTest {
    @Test
    void topologyDeclaresDurableQueueQuarantineAndBothOutcomeBindings() {
        Declarables topology = new TenantProvisioningConfiguration()
                .tenantProvisioningTopology("alop.events", "alop-tenant.tenant-provisioning");

        var queues = topology.getDeclarablesByType(Queue.class);
        assertEquals(2, queues.size());
        Queue outcomes = queues.stream()
                .filter(q -> q.getName().equals("alop-tenant.tenant-provisioning"))
                .findFirst().orElseThrow();
        assertTrue(outcomes.isDurable());
        assertFalse(outcomes.isAutoDelete());
        assertEquals("", outcomes.getArguments().get("x-dead-letter-exchange"));
        assertEquals("alop-tenant.tenant-provisioning.quarantine",
                outcomes.getArguments().get("x-dead-letter-routing-key"));

        Set<String> routingKeys = topology.getDeclarablesByType(Binding.class).stream()
                .map(Binding::getRoutingKey)
                .collect(Collectors.toSet());
        assertEquals(Set.of(TenantProvisioningEventParser.COMPLETED, TenantProvisioningEventParser.FAILED),
                routingKeys);
    }

    @Test
    void springListenerUsesManualAckAndConfiguredQueue() throws Exception {
        var method = TenantProvisioningConsumer.class.getMethod("receive", Message.class, Channel.class);
        RabbitListener listener = method.getAnnotation(RabbitListener.class);
        assertNotNull(listener);
        assertEquals("MANUAL", listener.ackMode());
        assertTrue(Arrays.stream(listener.queues()).anyMatch(q -> q.contains("alop.tenant.provisioning.queue")));
    }

    @Test
    void configurationBindsExplicitRoutePropertiesAndWiresProvisioningBeans() throws Exception {
        try (TenantProvisioningFixture fixture = new TenantProvisioningFixture();
             AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext()) {
            spring.getEnvironment().getPropertySources().addFirst(new MapPropertySource("tenant", Map.of(
                    "alop.messaging.internal.service-name", "alop-tenant",
                    "alop.tenant.worker-id", "23",
                    "alop.tenant.provisioning.route-type", "SHARED_SCHEMA",
                    "alop.tenant.provisioning.datasource-key", "ds-primary",
                    "alop.tenant.provisioning.region", "cn-east-1",
                    "alop.tenant.provisioning.namespace-prefix", "alop")));
            spring.registerBean(DataSource.class, () -> fixture.dataSource);
            spring.registerBean("rabbitListenerContainerFactory", SimpleRabbitListenerContainerFactory.class, () -> {
                SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
                factory.setConnectionFactory(new CachingConnectionFactory("127.0.0.1"));
                factory.setAutoStartup(false);
                return factory;
            });
            spring.register(InternalEventContextAutoConfiguration.class,
                    TenantCreateConfiguration.class,
                    TenantProvisioningConfiguration.class);
            spring.refresh();

            TenantProvisioningPolicy policy = spring.getBean(TenantProvisioningPolicy.class);
            assertTrue(policy.routeConfigured());
            assertEquals("SHARED_SCHEMA", policy.route().routeType());
            assertEquals("ds-primary", policy.route().datasourceKey());
            assertEquals("cn-east-1", policy.route().region());
            assertEquals("alop-storage", policy.route().storageNamespace());
            assertNotNull(spring.getBean(TenantProvisioningCompletionService.class));
            assertNotNull(spring.getBean(TenantProvisioningConsumer.class));
            spring.getBean(InternalEventContext.Provider.class).context().requireService("alop-tenant");
        }
    }
}
