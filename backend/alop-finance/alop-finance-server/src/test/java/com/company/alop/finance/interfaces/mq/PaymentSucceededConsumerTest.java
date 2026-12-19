package com.company.alop.finance.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class PaymentSucceededConsumerTest {

  @Test
  void consumesPaymentSucceededIdempotentlyAndRejectsPoisonPayload() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finmq_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload VARCHAR(4096) NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
    }

    // JdbcInboxDeduplicator intentionally matches MySQL duplicate-key error code 1062.
    DataSource mysqlCompatDs = mysqlDuplicateCodeProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-finance");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(12);
    PaymentSucceededConsumer consumer = new PaymentSucceededConsumer(
        mysqlCompatDs, new JdbcInboxDeduplicator(ids), provider,
        new AtomicLong(5000L)::incrementAndGet, Clock.systemUTC(),
        new com.company.alop.framework.outbox.JdbcOutboxStore());

    String payload = """
        {"eventId":"evt-pay-1","eventType":"payment.payment.succeeded.v1","eventVersion":"1.0",
         "aggregateType":"PaymentOrder","aggregateId":"101","aggregateVersion":1,
         "tenantId":"10","traceId":"tr-1","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"paymentOrderId":101,"paymentNo":"PAY-101","transactionId":9001,
                 "channel":"WECHAT","channelTradeNo":"WX-1","customerId":300,
                 "amount":"1200.50","currency":"CNY","paidAt":"2026-12-19T00:00:00Z"}}
        """;

    assertTrue(consumer.processPayload(payload));
    // Duplicate delivery returns false without duplicating collection_record
    assertFalse(consumer.processPayload(payload));
    assertThrows(IllegalArgumentException.class, () -> consumer.processPayload("{\"eventType\":\"other\"}"));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM collection_record WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id = 10")) {
      assertTrue(rs.next());
      assertEquals("finance.collection.created.v1", rs.getString(1));
      String outPayload = rs.getString(2);
      assertTrue(outPayload.contains("\"sourceType\":\"PAYMENT_TRANSACTION\""));
      assertTrue(outPayload.contains("\"sourceId\":\"9001\""));
      assertTrue(outPayload.contains("\"amount\":\"1200.50\""));
      assertFalse(rs.next());
    }
  }

  private static DataSource mysqlDuplicateCodeProxy(DataSource delegate) {
    return (DataSource) Proxy.newProxyInstance(
        PaymentSucceededConsumerTest.class.getClassLoader(),
        new Class<?>[] {DataSource.class},
        (p, method, args) -> {
          Object out = invoke(delegate, method, args);
          if ("getConnection".equals(method.getName()) && out instanceof Connection conn) {
            return Proxy.newProxyInstance(
                PaymentSucceededConsumerTest.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (cp, cm, ca) -> {
                  Object co = invoke(conn, cm, ca);
                  if ("prepareStatement".equals(cm.getName()) && co instanceof PreparedStatement ps) {
                    return Proxy.newProxyInstance(
                        PaymentSucceededConsumerTest.class.getClassLoader(),
                        new Class<?>[] {PreparedStatement.class},
                        (pp, pm, pa) -> {
                          try {
                            return invoke(ps, pm, pa);
                          } catch (SQLException ex) {
                            if (ex.getErrorCode() == 23505) {
                              throw new SQLException(ex.getMessage(), "23000", 1062, ex);
                            }
                            throw ex;
                          }
                        });
                  }
                  return co;
                });
          }
          return out;
        });
  }

  private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
    try {
      return method.invoke(target, args);
    } catch (InvocationTargetException ex) {
      throw ex.getTargetException();
    }
  }
}
