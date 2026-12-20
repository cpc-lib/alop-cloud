package com.company.alop.billing.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class SaleBillingRequestedConsumerTest {

  @Test
  void createsSaleDraftBillWithEscrowAndMilestoneIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:bill_sale_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE bill (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL, payable_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL, source_type VARCHAR(16) NOT NULL, milestone_id BIGINT NULL, escrow_account_id BIGINT NULL)");
      st.execute("CREATE TABLE bill_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, description VARCHAR(512), quantity DECIMAL(20,6) NOT NULL, unit_price DECIMAL(20,8) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL, final_amount DECIMAL(18,2) NOT NULL, source_rule_id BIGINT NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
    }
    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-billing");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(18);
    SaleBillingRequestedConsumer consumer = new SaleBillingRequestedConsumer(
        compatDs, new JdbcInboxDeduplicator(ids), provider, new AtomicLong(200L)::incrementAndGet);

    String payload = "{\"eventId\":\"evt-sb-1\",\"eventType\":\"sales.billing.requested.v1\",\"tenantId\":\"10\","
        + "\"aggregateVersion\":1,\"data\":{\"contractId\":9001,\"customerId\":300,\"milestoneId\":8001,"
        + "\"escrowAccountId\":77,\"milestoneType\":\"DOWN_PAYMENT\",\"plannedAmount\":\"500000.00\",\"dueDate\":\"2026-12-26\"}}";
    assertTrue(consumer.processPayload(payload));
    assertFalse(consumer.processPayload(payload));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT source_type, milestone_id, escrow_account_id, payable_amount FROM bill WHERE tenant_id=10")) {
      assertTrue(rs.next());
      assertEquals("SALE", rs.getString(1));
      assertEquals(8001L, rs.getLong(2));
      assertEquals(77L, rs.getLong(3));
      assertEquals("500000.00", rs.getBigDecimal(4).toPlainString());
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
