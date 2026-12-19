package com.company.alop.billing.interfaces.mq;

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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AgreementSignedConsumerTest {

  @Test
  void consumesAgreementSignedIdempotentlyIntoDraftBillAndRejectsPoisonPayload() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:billmq_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE bill (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, issued_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0, UNIQUE KEY uk_bill(tenant_id, bill_no))");
      st.execute("CREATE TABLE bill_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, bill_id BIGINT NOT NULL, charge_type VARCHAR(32) NOT NULL, description VARCHAR(512), quantity DECIMAL(20,6) NOT NULL, unit_price DECIMAL(20,8) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL DEFAULT 0, final_amount DECIMAL(18,2) NOT NULL, source_rule_id BIGINT NOT NULL, calculation_trace VARCHAR(1024) NOT NULL)");
    }

    DataSource mysqlCompatDs = mysqlDuplicateCodeProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-billing");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(18);
    AgreementSignedConsumer consumer = new AgreementSignedConsumer(
        mysqlCompatDs, new JdbcInboxDeduplicator(ids), provider, new AtomicLong(6000L)::incrementAndGet);

    String payload = """
        {"eventId":"evt-ag-1","eventType":"agreement.agreement.signed.v1","eventVersion":"1.0",
         "aggregateType":"Agreement","aggregateId":"2001","aggregateVersion":2,
         "tenantId":"10","traceId":"tr-1","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"agreementId":2001,"agreementNo":"AG-002","customerId":502,
                 "agreementType":"LEASE","startTime":"2026-12-20T00:00:00Z",
                 "endTime":"2027-12-20T00:00:00Z","currency":"CNY","totalAmount":"60000.00",
                 "items":[{"resourceUnitId":101,"offeringId":701,
                           "startTime":"2026-12-20T00:00:00Z","endTime":"2027-12-20T00:00:00Z"}]}}
        """;

    assertTrue(consumer.processPayload(payload));
    assertFalse(consumer.processPayload(payload));
    assertThrows(IllegalArgumentException.class, () -> consumer.processPayload("{\"eventType\":\"other\"}"));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*), MAX(payable_amount), MAX(status) FROM bill WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
      assertEquals("60000.00", rs.getBigDecimal(2).toPlainString());
      assertEquals("DRAFT", rs.getString(3));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*), MAX(charge_type) FROM bill_item WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
      assertEquals("RENT", rs.getString(2));
    }
  }

  private static DataSource mysqlDuplicateCodeProxy(DataSource delegate) {
    return (DataSource) Proxy.newProxyInstance(
        AgreementSignedConsumerTest.class.getClassLoader(),
        new Class<?>[] {DataSource.class},
        (p, method, args) -> {
          Object out = invoke(delegate, method, args);
          if ("getConnection".equals(method.getName()) && out instanceof Connection conn) {
            return Proxy.newProxyInstance(
                AgreementSignedConsumerTest.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (cp, cm, ca) -> {
                  Object co = invoke(conn, cm, ca);
                  if ("prepareStatement".equals(cm.getName()) && co instanceof PreparedStatement ps) {
                    return Proxy.newProxyInstance(
                        AgreementSignedConsumerTest.class.getClassLoader(),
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
