package cc.ivera.alop.finance.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.finance.application.service.FinanceAllocationService;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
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

class InvoiceQuotaEventConsumerTest {

  @Test
  void reservesCommitsAndReleasesInvoiceQuotaIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:fin_iq_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE payment_allocation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_id BIGINT NOT NULL, receivable_id BIGINT NOT NULL, allocation_amount DECIMAL(18,2) NOT NULL, reserved_invoice_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, allocation_type VARCHAR(32) NOT NULL, operator_id BIGINT NULL, allocated_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE invoice_quota_reservation (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, allocation_id BIGINT NOT NULL, invoice_application_id BIGINT NOT NULL, reserved_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE KEY uk_quota_app(tenant_id, invoice_application_id))");
      st.execute("INSERT INTO payment_allocation (id, tenant_id, collection_id, receivable_id, allocation_amount, allocation_type, operator_id, allocated_at, status) VALUES (984101, 100, 984001, 984201, 5520.00, 'MANUAL', 1001, CURRENT_TIMESTAMP, 'POSTED')");
    }
    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-finance");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(21);
    InvoiceQuotaEventConsumer consumer = new InvoiceQuotaEventConsumer(
        compatDs, new JdbcInboxDeduplicator(ids), provider, new AtomicLong(500L)::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-28T07:00:00Z"), ZoneOffset.UTC));

    String submitted = """
        {"eventId":"evt-app-1","eventType":"invoice.application.submitted.v1","tenantId":"100","aggregateVersion":0,
         "data":{"applicationId":9991,"allocationId":984101,"customerId":1001,"requestedAmount":"2000.00"}}
        """;
    assertTrue(consumer.processPayload(submitted, InvoiceQuotaEventConsumer.EVENT_APP_SUBMITTED));
    assertFalse(consumer.processPayload(submitted, InvoiceQuotaEventConsumer.EVENT_APP_SUBMITTED));
    assertQuotaState(ds, 9991L, "RESERVED", "2000.00");

    String issued = """
        {"eventId":"evt-iss-1","eventType":"invoice.invoice.issued.v1","tenantId":"100","aggregateVersion":1,
         "data":{"invoiceId":8881,"applicationId":9991,"allocationId":984101,"customerId":1001,"amount":"2000.00"}}
        """;
    assertTrue(consumer.processPayload(issued, InvoiceQuotaEventConsumer.EVENT_INVOICE_ISSUED));
    assertFalse(consumer.processPayload(issued, InvoiceQuotaEventConsumer.EVENT_INVOICE_ISSUED));
    assertQuotaState(ds, 9991L, "COMMITTED", "2000.00");

    String redFlushed = """
        {"eventId":"evt-red-1","eventType":"invoice.invoice.red_flushed.v1","tenantId":"100","aggregateVersion":2,
         "data":{"invoiceId":8881,"redInvoiceId":8889,"applicationId":9991,"allocationId":984101,"customerId":1001,"amount":"2000.00"}}
        """;
    assertTrue(consumer.processPayload(redFlushed, InvoiceQuotaEventConsumer.EVENT_INVOICE_RED_FLUSHED));
    assertFalse(consumer.processPayload(redFlushed, InvoiceQuotaEventConsumer.EVENT_INVOICE_RED_FLUSHED));
    assertQuotaState(ds, 9991L, "RELEASED", "2000.00");

    // Verify synchronous anti-double-invoicing guard & red-flush re-apply unlock
    FinanceAllocationService allocService = new FinanceAllocationService(
        ds, new AtomicLong(900L)::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-28T07:05:00Z"), ZoneOffset.UTC));
    assertEquals("RESERVED",
        allocService.reserveInvoiceQuota(100L, 9992L, 984101L, new BigDecimal("5520.00")).status());
    BusinessException dupEx = assertThrows(BusinessException.class,
        () -> allocService.reserveInvoiceQuota(100L, 9993L, 984101L, new BigDecimal("1.00")));
    assertEquals("INVOICE_QUOTA_EXCEEDED", dupEx.error().code());
    assertEquals(409, dupEx.error().httpStatus());
    // Compensating release frees quota back to 5520.00
    assertEquals("RELEASED", allocService.releaseInvoiceQuota(100L, 9992L).status());
    assertEquals("RESERVED",
        allocService.reserveInvoiceQuota(100L, 9993L, 984101L, new BigDecimal("100.00")).status());
  }

  private static void assertQuotaState(DataSource ds, long appId, String expectedStatus, String expectedAmount) throws Exception {
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT status, reserved_amount FROM invoice_quota_reservation WHERE invoice_application_id = " + appId)) {
      assertTrue(rs.next());
      assertEquals(expectedStatus, rs.getString(1));
      assertEquals(expectedAmount, rs.getBigDecimal(2).toPlainString());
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
