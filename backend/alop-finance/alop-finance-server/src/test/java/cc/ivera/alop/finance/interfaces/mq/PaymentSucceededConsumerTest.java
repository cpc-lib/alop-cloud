package cc.ivera.alop.finance.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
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
        new cc.ivera.alop.framework.outbox.JdbcOutboxStore());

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

  @Test
  void autoCreditsDepositTopUpAndAllocatesReceivableOnPaymentSucceeded() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finmq_topup_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, receivable_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, due_date DATE NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, receivable_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, outstanding_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, deposit_account_id BIGINT NOT NULL, transaction_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, occurred_at TIMESTAMP NOT NULL, reason VARCHAR(512), idempotency_key VARCHAR(128), created_by BIGINT, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO security_deposit_account VALUES (77, 100, 9002, 1001, 'CNY', 22400.00, 12000.00, 0, 0, 0, 12000.00, 'TOP_UP_REQUIRED', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO receivable VALUES (88, 100, 'AR-DEP-TOPUP-9002', 1001, 9002, -9002, 'DEPOSIT_TOP_UP', DATE '2027-01-05', 10400.00, 0, 10400.00, 0, 10400.00, 'OPEN', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    DataSource mysqlCompatDs = mysqlDuplicateCodeProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-finance");
    PaymentSucceededConsumer consumer = new PaymentSucceededConsumer(
        mysqlCompatDs, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(12)), provider,
        new AtomicLong(6000L)::incrementAndGet, Clock.systemUTC());

    String payload = """
        {"eventId":"evt-topup-1","eventType":"payment.payment.succeeded.v1","eventVersion":"1.0",
         "aggregateType":"PaymentOrder","aggregateId":"202","aggregateVersion":1,
         "tenantId":"100","traceId":"tr-topup-1","occurredAt":"2026-12-28T03:45:00Z",
         "data":{"paymentOrderId":202,"paymentNo":"PAY-TOPUP-202","transactionId":9902,
                 "channel":"WECHAT","channelTradeNo":"WX-TOPUP-1","customerId":1001,
                 "amount":"10400.00","currency":"CNY","paidAt":"2026-12-28T03:45:00Z",
                 "businessRelations":[{"businessType":"DEPOSIT_TOP_UP","businessId":9002,"expectedAmount":"10400.00"}]}}
        """;

    assertTrue(consumer.processPayload(payload));
    assertFalse(consumer.processPayload(payload));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      try (ResultSet rs = st.executeQuery("SELECT available_balance, status FROM security_deposit_account WHERE id = 77")) {
        assertTrue(rs.next());
        assertEquals(new java.math.BigDecimal("22400.00"), rs.getBigDecimal(1));
        assertEquals("HELD", rs.getString(2));
      }
      try (ResultSet rs = st.executeQuery("SELECT outstanding_amount, status FROM receivable WHERE id = 88")) {
        assertTrue(rs.next());
        assertEquals(new java.math.BigDecimal("0.00"), rs.getBigDecimal(1));
        assertEquals("SETTLED", rs.getString(2));
      }
      try (ResultSet rs = st.executeQuery("SELECT unallocated_amount, status FROM collection_record WHERE tenant_id = 100")) {
        assertTrue(rs.next());
        assertEquals(new java.math.BigDecimal("0.00"), rs.getBigDecimal(1));
        assertEquals("ALLOCATED", rs.getString(2));
      }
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
