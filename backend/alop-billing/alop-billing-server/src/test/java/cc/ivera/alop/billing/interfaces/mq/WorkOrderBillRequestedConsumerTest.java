package cc.ivera.alop.billing.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WorkOrderBillRequestedConsumerTest {

  @Test
  void createsRepairDraftBillIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:bill_wo_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload CLOB NOT NULL, status VARCHAR(16) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, published_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE bill (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL, payable_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, issued_at TIMESTAMP NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL)");
      st.execute("CREATE TABLE bill_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, description VARCHAR(512), quantity DECIMAL(20,6) NOT NULL, unit_price DECIMAL(20,8) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL, final_amount DECIMAL(18,2) NOT NULL, source_rule_id BIGINT NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
    }
    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-billing");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(19);
    WorkOrderBillRequestedConsumer consumer = new WorkOrderBillRequestedConsumer(
        compatDs, new JdbcInboxDeduplicator(ids), provider, new AtomicLong(300L)::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-28T06:00:00Z"), ZoneOffset.UTC),
        new JdbcOutboxStore());

    String payload = "{\"eventId\":\"evt-wo-bill-1\",\"eventType\":\"operations.work_order.bill_requested.v1\",\"tenantId\":\"100\","
        + "\"aggregateVersion\":2,\"data\":{\"workOrderId\":985001,\"workOrderNo\":\"WO-DEMO-QUOTED-01\","
        + "\"customerId\":1001,\"agreementId\":981001,\"totalAmount\":\"320.00\",\"currency\":\"CNY\",\"payerType\":\"TENANT\"}}";
    assertTrue(consumer.processPayload(payload));
    assertFalse(consumer.processPayload(payload));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT bill_no, agreement_id, customer_id, payable_amount, status FROM bill WHERE tenant_id=100")) {
      assertTrue(rs.next());
      assertEquals("BILL-WO-985001", rs.getString(1));
      assertEquals(981001L, rs.getLong(2));
      assertEquals(1001L, rs.getLong(3));
      assertEquals("320.00", rs.getBigDecimal(4).toPlainString());
      assertEquals("ISSUED", rs.getString(5));
      assertFalse(rs.next());
    }
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT charge_type, final_amount FROM bill_item WHERE tenant_id=100")) {
      assertTrue(rs.next());
      assertEquals("REPAIR", rs.getString(1));
      assertEquals("320.00", rs.getBigDecimal(2).toPlainString());
      assertFalse(rs.next());
    }
    List<String> outboxTypes = new ArrayList<>();
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT event_type FROM mq_outbox ORDER BY id ASC")) {
      while (rs.next()) {
        outboxTypes.add(rs.getString(1));
      }
    }
    assertEquals(List.of(
        WorkOrderBillRequestedConsumer.CREATED_EVENT_TYPE,
        WorkOrderBillRequestedConsumer.BILL_ISSUED_EVENT_TYPE), outboxTypes);
  }

  private static DataSource mysqlDupProxy(DataSource delegate) {
    return (DataSource) Proxy.newProxyInstance(
        DataSource.class.getClassLoader(), new Class<?>[]{DataSource.class}, (p, m, a) -> {
          Object res = invoke(delegate, m, a);
          return "getConnection".equals(m.getName()) ? connProxy((Connection) res) : res;
        });
  }

  private static Connection connProxy(Connection delegate) {
    return (Connection) Proxy.newProxyInstance(
        Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, (p, m, a) -> {
          Object res = invoke(delegate, m, a);
          return "prepareStatement".equals(m.getName()) ? psProxy((PreparedStatement) res) : res;
        });
  }

  private static PreparedStatement psProxy(PreparedStatement delegate) {
    return (PreparedStatement) Proxy.newProxyInstance(
        PreparedStatement.class.getClassLoader(), new Class<?>[]{PreparedStatement.class}, (p, m, a) -> {
          try {
            return invoke(delegate, m, a);
          } catch (SQLException ex) {
            if ("23505".equals(ex.getSQLState())) {
              throw new SQLException(ex.getMessage(), ex.getSQLState(), 1062, ex);
            }
            throw ex;
          }
        });
  }

  private static Object invoke(Object target, Method m, Object[] a) throws Throwable {
    try {
      return m.invoke(target, a);
    } catch (InvocationTargetException ex) {
      throw ex.getTargetException();
    }
  }
}
