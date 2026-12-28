package cc.ivera.alop.ap.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WorkOrderApPayableConsumerTest {

  @Test
  void consumesWorkOrderDispatchPayableIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ap_wo_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE payable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payable_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL, payable_amount DECIMAL(18,2) NOT NULL, paid_amount DECIMAL(18,2) NOT NULL, outstanding_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE KEY uk_payable_source (tenant_id, source_type, source_id))");
    }
    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-ap");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(16);
    WorkOrderApPayableConsumer consumer = new WorkOrderApPayableConsumer(
        compatDs, new JdbcInboxDeduplicator(ids), provider, new AtomicLong(400L)::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-28T06:00:00Z"), ZoneOffset.UTC));

    String payload = "{\"eventId\":\"evt-wo-ap-1\",\"eventType\":\"operations.work_order.ap_payable_requested.v1\",\"tenantId\":\"100\","
        + "\"aggregateVersion\":3,\"data\":{\"workOrderId\":985001,\"dispatchId\":985201,"
        + "\"assigneeType\":\"EXTERNAL_FREELANCER\",\"assigneeId\":2001,\"supplierId\":987001,"
        + "\"vendorSettleAmount\":\"180.00\",\"currency\":\"CNY\"}}";
    assertTrue(consumer.processPayload(payload));
    assertFalse(consumer.processPayload(payload));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT payable_no, supplier_id, source_type, source_id, payable_amount, status FROM payable WHERE tenant_id=100")) {
      assertTrue(rs.next());
      assertEquals("AP-WO-985201", rs.getString(1));
      assertEquals(987001L, rs.getLong(2));
      assertEquals("WORK_ORDER_DISPATCH", rs.getString(3));
      assertEquals(985201L, rs.getLong(4));
      assertEquals("180.00", rs.getBigDecimal(5).toPlainString());
      assertEquals("OPEN", rs.getString(6));
      assertFalse(rs.next());
    }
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
