package cc.ivera.alop.operations.interfaces.mq;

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
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WorkOrderBillingBackwriteConsumerTest {

  @Test
  void backwritesBillIdAndApPayableIdIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ops_bw_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE work_order_charge (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, work_order_id BIGINT NOT NULL, charge_mode VARCHAR(32) NOT NULL, payer_type VARCHAR(32) NOT NULL, responsibility_reason VARCHAR(256) NULL, material_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, labor_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00, total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, vendor_settle_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, currency CHAR(3) NOT NULL DEFAULT 'CNY', payment_status VARCHAR(32) NOT NULL DEFAULT 'BILLED', bill_id BIGINT NULL, ap_payable_id BIGINT NULL, user_confirmed_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO work_order_charge (id, tenant_id, work_order_id, charge_mode, payer_type, total_amount, vendor_settle_amount, payment_status, version, updated_at) VALUES (1, 100, 985001, 'PAID', 'TENANT', 220.00, 110.00, 'BILLED', 1, CURRENT_TIMESTAMP)");
    }

    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-operations");
    WorkOrderBillingBackwriteConsumer consumer = new WorkOrderBillingBackwriteConsumer(
        compatDs, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(29)), provider,
        Clock.fixed(Instant.parse("2026-12-28T07:30:00Z"), ZoneOffset.UTC));

    String billEvt = "{\"eventId\":\"evt-bw-bill-1\",\"eventType\":\"billing.work_order_bill.created.v1\",\"tenantId\":\"100\","
        + "\"aggregateVersion\":0,\"data\":{\"workOrderId\":985001,\"billId\":770001,\"billNo\":\"BILL-WO-985001\",\"amount\":\"220.00\"}}";
    assertTrue(consumer.processPayload(billEvt, WorkOrderBillingBackwriteConsumer.BILL_CREATED_EVENT));
    assertFalse(consumer.processPayload(billEvt, WorkOrderBillingBackwriteConsumer.BILL_CREATED_EVENT));

    String apEvt = "{\"eventId\":\"evt-bw-ap-1\",\"eventType\":\"ap.work_order_payable.created.v1\",\"tenantId\":\"100\","
        + "\"aggregateVersion\":0,\"data\":{\"workOrderId\":985001,\"dispatchId\":985201,\"payableId\":880001,\"payableNo\":\"AP-WO-985201\",\"amount\":\"110.00\"}}";
    assertTrue(consumer.processPayload(apEvt, WorkOrderBillingBackwriteConsumer.AP_PAYABLE_CREATED_EVENT));
    assertFalse(consumer.processPayload(apEvt, WorkOrderBillingBackwriteConsumer.AP_PAYABLE_CREATED_EVENT));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT bill_id, ap_payable_id, version FROM work_order_charge WHERE work_order_id = 985001")) {
      assertTrue(rs.next());
      assertEquals(770001L, rs.getLong(1));
      assertEquals(880001L, rs.getLong(2));
      assertEquals(3, rs.getInt(3));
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
