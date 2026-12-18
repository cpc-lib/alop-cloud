package com.company.alop.tenant.provisioning;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.company.alop.tenant.interfaces.mq.TenantProvisioningConsumer;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Delivery;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

class TenantProvisioningConsumerTest {
    private TenantProvisioningFixture f;
    private final List<String> acks = new ArrayList<>();

    @BeforeEach
    void setup() throws Exception {
        f = new TenantProvisioningFixture();
    }

    @AfterEach
    void close() throws Exception {
        f.close();
    }

    @Test
    void ackObservesCommittedActiveTenantBaselineInboxAndCreatedOutbox() throws Exception {
        var consumer = f.consumer(f.configuredPolicy());
        Delivery delivery = f.delivery(f.completedEvent());

        assertTrue(consumer.handle(ackCheckingChannel(true), delivery));
        assertTrue(consumer.handle(ackCheckingChannel(true), delivery));

        assertEquals(List.of("ack", "ack"), acks);
        assertEquals("ACTIVE", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("1", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(1, f.count("tenant_quota"));
        assertEquals(2, f.count("tenant_feature"));
        assertEquals(1, f.count("tenant_route"));
        assertEquals(1, f.count("mq_outbox"));
        assertEquals(1, f.count("mq_inbox"));
        assertEquals("PROCESSED", f.value("SELECT status FROM mq_inbox"));
    }

    @Test
    void duplicateIamFailureEventCreatesExactlyOneManualTaskAndKeepsTenantCreating() throws Exception {
        var consumer = f.consumer(f.configuredPolicy());
        Delivery delivery = f.delivery(f.failedEvent("TENANT_ADMIN_ROLE_CONFLICT"));

        assertTrue(consumer.handle(ackCheckingChannel(false), delivery));
        assertTrue(consumer.handle(ackCheckingChannel(false), delivery));

        assertEquals(List.of("ack", "ack"), acks);
        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        assertEquals(1, f.count("integration_task"));
        assertEquals("TENANT_ADMIN_ROLE_CONFLICT", f.value("SELECT last_error_code FROM integration_task"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals("PROCESSED", f.value("SELECT status FROM mq_inbox"));
    }

    @Test
    void outboxFailureRollsBackInboxAndBaselineThenRequeues() throws Exception {
        f.sql("ALTER TABLE mq_outbox ADD CONSTRAINT reject_outbox CHECK (id < 0)");
        var consumer = f.consumer(f.configuredPolicy());

        assertFalse(consumer.handle(ackCheckingChannel(true), f.delivery(f.completedEvent())));
        assertEquals(List.of("nack:true"), acks);
        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals("0", f.value("SELECT version FROM tenant WHERE id=42"));
        for (String table : new String[] {"mq_inbox", "mq_outbox", "tenant_quota", "tenant_feature", "tenant_route"}) {
            assertEquals(0, f.count(table), table);
        }
    }

    @Test
    void commitFailureRollsBackAndRequeuesWithoutAck() throws Exception {
        DataSource failingCommit = (DataSource) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {DataSource.class}, (proxy, method, args) -> {
                    Connection db = f.dataSource.getConnection();
                    return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class},
                            (conn, op, params) -> {
                                if ("commit".equals(op.getName())) {
                                    throw new SQLException("commit failure");
                                }
                                try {
                                    return op.invoke(db, params);
                                } catch (InvocationTargetException failure) {
                                    throw failure.getCause();
                                }
                            });
                });
        TenantProvisioningConsumer consumer = new TenantProvisioningConsumer(
                failingCommit, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(22)),
                f.provider, f.completionService(f.configuredPolicy()), "alop-tenant.tenant-provisioning");

        assertFalse(consumer.handle(ackCheckingChannel(true), f.delivery(f.completedEvent())));
        assertEquals(List.of("nack:true"), acks);
        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
        assertEquals(0, f.count("mq_inbox"));
        assertEquals(0, f.count("mq_outbox"));
    }

    @Test
    void headerMismatchAndUnaddressableEventAreQuarantinedBeforeInbox() throws Exception {
        var consumer = f.consumer(f.configuredPolicy());

        Delivery original = f.delivery(f.completedEvent());
        var mismatchedHeaders = new HashMap<>(original.getProperties().getHeaders());
        mismatchedHeaders.put("tenantId", "99");
        Delivery mismatched = new Delivery(original.getEnvelope(),
                original.getProperties().builder().headers(mismatchedHeaders).build(), original.getBody());
        assertFalse(consumer.handle(ackCheckingChannel(true), mismatched));

        ObjectNode unaddressable = f.completedEvent();
        ((ObjectNode) unaddressable.path("data")).remove("tenantCreateRequestId");
        assertFalse(consumer.handle(ackCheckingChannel(true), f.delivery(unaddressable)));

        ObjectNode unsupportedType = f.completedEvent();
        unsupportedType.put("eventType", "tenant.provisioning.requested.v1");
        assertFalse(consumer.handle(ackCheckingChannel(true), f.delivery(unsupportedType)));

        assertEquals(List.of("nack:false", "nack:false", "nack:false"), acks);
        assertEquals(0, f.count("mq_inbox"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
    }

    @Test
    void duplicateJsonKeysInRawDeliveryAreQuarantinedBeforeInbox() throws Exception {
        var consumer = f.consumer(f.configuredPolicy());
        String rawDuplicateJson = """
                {
                  "eventId":"iam-dup-key-1",
                  "eventType":"iam.tenant.provisioning.completed.v1",
                  "eventVersion":"1.0",
                  "tenantId":"42",
                  "aggregateType":"Tenant",
                  "aggregateId":"42",
                  "aggregateVersion":0,
                  "traceId":"trace-42",
                  "correlationId":"create-42",
                  "occurredAt":"2026-10-27T00:00:00Z",
                  "data":{
                    "tenantId":"42",
                    "adminUserId":7,
                    "adminUserId":999,
                    "membershipId":101,
                    "adminRoleId":201,
                    "tenantCreateRequestId":"create-42"
                  }
                }
                """;
        Delivery rawDelivery = new Delivery(
                new com.rabbitmq.client.Envelope(21L, false, "alop.events", "iam.tenant.provisioning.completed.v1"),
                new com.rabbitmq.client.AMQP.BasicProperties.Builder()
                        .messageId("iam-dup-key-1")
                        .type("iam.tenant.provisioning.completed.v1")
                        .headers(java.util.Map.of(
                                "eventId", "iam-dup-key-1",
                                "eventType", "iam.tenant.provisioning.completed.v1",
                                "eventVersion", "1.0",
                                "tenantId", "42"))
                        .build(),
                rawDuplicateJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertFalse(consumer.handle(ackCheckingChannel(true), rawDelivery));
        assertEquals(List.of("nack:false"), acks);
        assertEquals(0, f.count("mq_inbox"));
        assertEquals(0, f.count("mq_outbox"));
        assertEquals("CREATING", f.value("SELECT status FROM tenant WHERE id=42"));
    }

    @Test
    void springAdapterPreservesBrokerIdentityAndSubscribesWithManualAck() throws Exception {
        var consumer = f.consumer(f.configuredPolicy());
        Delivery delivery = f.delivery(f.completedEvent());
        MessageProperties props = new MessageProperties();
        props.setDeliveryTag(19L);
        props.setRedelivered(false);
        props.setMessageId(delivery.getProperties().getMessageId());
        props.setType(delivery.getProperties().getType());
        props.getHeaders().putAll(delivery.getProperties().getHeaders());

        consumer.receive(new Message(delivery.getBody(), props), ackCheckingChannel(true));
        assertEquals(List.of("ack"), acks);

        List<String> calls = new ArrayList<>();
        Channel subscribeChannel = (Channel) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {Channel.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    if ("basicConsume".equals(method.getName())) {
                        assertEquals(false, args[1]);
                        return "tenant-consumer";
                    }
                    return null;
                });
        assertEquals("tenant-consumer", consumer.subscribe(subscribeChannel, "alop-tenant.tenant-provisioning"));
        assertEquals(List.of("basicQos", "basicConsume"), calls);
    }

    private Channel ackCheckingChannel(boolean expectOutbox) {
        return (Channel) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {Channel.class}, (proxy, method, args) -> {
                    if ("basicAck".equals(method.getName())) {
                        assertEquals("PROCESSED", f.value("SELECT status FROM mq_inbox"));
                        if (expectOutbox) {
                            assertEquals("ACTIVE", f.value("SELECT status FROM tenant WHERE id=42"));
                            assertEquals(1, f.count("mq_outbox"));
                        } else {
                            assertEquals(1, f.count("integration_task"));
                        }
                        acks.add("ack");
                    } else if ("basicNack".equals(method.getName())) {
                        acks.add("nack:" + args[2]);
                    }
                    return null;
                });
    }
}
