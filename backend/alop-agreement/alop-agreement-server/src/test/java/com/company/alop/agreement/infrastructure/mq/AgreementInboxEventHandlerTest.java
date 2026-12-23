package com.company.alop.agreement.infrastructure.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.interfaces.mq.AgreementEventConsumer;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import com.rabbitmq.client.Channel;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

class AgreementInboxEventHandlerTest {

  private JdbcDataSource ds;
  private AgreementInboxEventHandler handler;
  private AgreementEventConsumer consumer;

  @BeforeEach
  void setUp() throws Exception {
    ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:aginb_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE (tenant_id, consumer_group, event_id))");
    }
    var factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider =
        (InternalEventContext.Provider) factory.invoke(null, "alop-agreement");
    handler = new AgreementInboxEventHandler(
        ds, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(1)), provider);
    consumer = new AgreementEventConsumer(handler);
  }

  private static String payload(String eventId, String eventType, String tenantId) {
    return "{\"eventId\":\"" + eventId + "\",\"eventType\":\"" + eventType
        + "\",\"tenantId\":\"" + tenantId + "\",\"aggregateVersion\":1}";
  }

  @Test
  void consumesSupportedEventOnceAndDeduplicatesRedelivery() throws Exception {
    String body = payload("evt-1", "finance.collection.created.v1", "100");
    assertTrue(handler.handle(body));
    assertFalse(handler.handle(body));
    try (Connection c = ds.getConnection(); Statement st = c.createStatement();
         ResultSet rs = st.executeQuery("SELECT status FROM mq_inbox WHERE event_id = 'evt-1'")) {
      assertTrue(rs.next());
      assertEquals("PROCESSED", rs.getString(1));
      assertFalse(rs.next());
    }
  }

  @Test
  void rejectsUnsupportedMalformedOrInvalidTenantPayloads() {
    assertThrows(IllegalArgumentException.class,
        () -> handler.handle(payload("evt-2", "unknown.event.v1", "100")));
    assertThrows(IllegalArgumentException.class,
        () -> handler.handle(payload("evt-3", "finance.collection.created.v1", "0")));
    assertThrows(IllegalArgumentException.class,
        () -> handler.handle("{\"eventType\":\"finance.collection.created.v1\"}"));
    assertThrows(IllegalArgumentException.class, () -> handler.handle("not-json"));
  }

  @Test
  void consumerAcksSuccessAndClassifiesMalformedVsTransientFailures() throws Exception {
    AtomicInteger acks = new AtomicInteger();
    AtomicInteger nacks = new AtomicInteger();
    AtomicBoolean requeue = new AtomicBoolean();
    Channel channel = (Channel) Proxy.newProxyInstance(
        Channel.class.getClassLoader(), new Class<?>[] {Channel.class},
        (proxy, method, args) -> {
          if ("basicAck".equals(method.getName())) { acks.incrementAndGet(); return null; }
          if ("basicNack".equals(method.getName())) {
            nacks.incrementAndGet();
            requeue.set((Boolean) args[2]);
            return null;
          }
          return defaultReturn(method.getReturnType());
        });

    consumer.onMessage(message(payload("evt-10", "asset.resource.sold.v1", "100")), channel);
    assertEquals(1, acks.get());
    assertEquals(0, nacks.get());

    consumer.onMessage(message("not-json"), channel);
    assertEquals(1, acks.get());
    assertEquals(1, nacks.get());
    assertFalse(requeue.get());

    AgreementInboxEventHandler failing = new AgreementInboxEventHandler(
        ds, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(2)), null) {
      @Override
      public boolean handle(String payloadJson) throws SQLException {
        throw new SQLException("db down");
      }
    };
    new AgreementEventConsumer(failing).onMessage(
        message(payload("evt-11", "asset.resource.sold.v1", "100")), channel);
    assertEquals(2, nacks.get());
    assertTrue(requeue.get());
  }

  private static Message message(String json) {
    return new Message(json.getBytes(StandardCharsets.UTF_8), new MessageProperties());
  }

  private static Object defaultReturn(Class<?> type) {
    if (!type.isPrimitive()) return null;
    if (type == boolean.class) return false;
    if (type == void.class) return null;
    if (type == long.class) return 0L;
    if (type == int.class) return 0;
    if (type == short.class) return (short) 0;
    if (type == byte.class) return (byte) 0;
    if (type == double.class) return 0d;
    if (type == float.class) return 0f;
    if (type == char.class) return (char) 0;
    return null;
  }
}
