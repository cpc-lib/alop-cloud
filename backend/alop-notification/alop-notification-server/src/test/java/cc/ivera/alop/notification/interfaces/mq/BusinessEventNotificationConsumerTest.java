package cc.ivera.alop.notification.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.notification.application.service.NotificationDispatchService;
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

class BusinessEventNotificationConsumerTest {

  @Test
  void consumesAgreementBillAndPaymentEventsIdempotentlyAndRejectsMalformedPayloads() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notifmq_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE notification_message (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, message_no VARCHAR(64) NOT NULL, category VARCHAR(32) NOT NULL, business_type VARCHAR(64) NOT NULL, business_id BIGINT NOT NULL, business_event_id VARCHAR(64) NULL, rule_code VARCHAR(64) NOT NULL, trigger_key VARCHAR(128) NOT NULL, recipient_ref_type VARCHAR(32) NOT NULL, recipient_ref_id BIGINT NULL, status VARCHAR(32) NOT NULL, priority INT NOT NULL DEFAULT 100, scheduled_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, dedup_key VARCHAR(256) NOT NULL, trace_id VARCHAR(64) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE KEY uk_notification_message_dedup(tenant_id, dedup_key), UNIQUE KEY uk_notification_message_no(tenant_id, message_no))");
    }

    DataSource mysqlCompatDs = mysqlDuplicateCodeProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider =
        (InternalEventContext.Provider) factory.invoke(null, "alop-notification");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(28);
    AtomicLong seq = new AtomicLong(8000L);
    NotificationDispatchService dispatch =
        new NotificationDispatchService(mysqlCompatDs, seq::incrementAndGet, Clock.systemUTC());
    BusinessEventNotificationConsumer consumer = new BusinessEventNotificationConsumer(
        mysqlCompatDs, new JdbcInboxDeduplicator(ids), dispatch, provider, seq::incrementAndGet);

    String agPayload = """
        {"eventId":"evt-ag-1","eventType":"agreement.agreement.signed.v1","eventVersion":"1.0",
         "aggregateType":"Agreement","aggregateId":"201","aggregateVersion":2,
         "tenantId":"10","traceId":"tr-ag-1","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"agreementId":201,"agreementNo":"AG-1","customerId":301,"agreementType":"LEASE",
                 "startTime":"2027-01-01T00:00:00Z","endTime":"2028-01-01T00:00:00Z",
                 "currency":"CNY","totalAmount":"12000.00","items":[]}}
        """;
    String billPayload = """
        {"eventId":"evt-bill-1","eventType":"billing.bill.issued.v1","eventVersion":"1.0",
         "aggregateType":"Bill","aggregateId":"401","aggregateVersion":1,
         "tenantId":"10","traceId":"tr-bill-1","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"billId":401,"billNo":"BILL-1","agreementId":201,"customerId":301,
                 "chargeType":"RENT","dueDate":"2027-01-10","payableAmount":"1000.00","currency":"CNY"}}
        """;
    String payPayload = """
        {"eventId":"evt-pay-1","eventType":"payment.payment.succeeded.v1","eventVersion":"1.0",
         "aggregateType":"PaymentOrder","aggregateId":"601","aggregateVersion":1,
         "tenantId":"10","traceId":"tr-pay-1","occurredAt":"2026-12-19T00:00:00Z",
         "data":{"paymentOrderId":601,"paymentNo":"PAY-1","customerId":301,"amount":"1000.00","currency":"CNY"}}
        """;

    String woQuotedPayload = """
        {"eventId":"evt-wo-q-1","eventType":"operations.work_order.quoted.v1","eventVersion":"1.0",
         "aggregateType":"WorkOrder","aggregateId":"801","aggregateVersion":0,
         "tenantId":"10","traceId":"tr-wo-q-1","occurredAt":"2026-12-28T00:00:00Z",
         "data":{"workOrderId":801,"customerId":301,"totalAmount":"280.00","currency":"CNY"}}
        """;
    String woCompletedPayload = """
        {"eventId":"evt-wo-c-1","eventType":"operations.work_order.completed.v1","eventVersion":"1.0",
         "aggregateType":"WorkOrder","aggregateId":"801","aggregateVersion":1,
         "tenantId":"10","traceId":"tr-wo-c-1","occurredAt":"2026-12-28T01:00:00Z",
         "data":{"workOrderId":801,"dispatchId":901,"customerId":301}}
        """;
    String invIssuedPayload = """
        {"eventId":"evt-inv-i-1","eventType":"invoice.invoice.issued.v1","eventVersion":"1.0",
         "aggregateType":"Invoice","aggregateId":"992001","aggregateVersion":0,
         "tenantId":"10","traceId":"tr-inv-i-1","occurredAt":"2026-12-28T02:00:00Z",
         "data":{"invoiceId":992001,"invoiceNo":"INV-2026-01","applicationId":991001,"customerId":301,"amount":"1060.00"}}
        """;
    String invRedPayload = """
        {"eventId":"evt-inv-r-1","eventType":"invoice.invoice.red_flushed.v1","eventVersion":"1.0",
         "aggregateType":"Invoice","aggregateId":"992001","aggregateVersion":1,
         "tenantId":"10","traceId":"tr-inv-r-1","occurredAt":"2026-12-28T03:00:00Z",
         "data":{"invoiceId":992001,"redInvoiceId":992099,"applicationId":991001,"customerId":301,"amount":"1060.00"}}
        """;

    assertTrue(consumer.processPayload(agPayload, BusinessEventNotificationConsumer.AGREEMENT_SIGNED_EVENT));
    assertFalse(consumer.processPayload(agPayload, BusinessEventNotificationConsumer.AGREEMENT_SIGNED_EVENT));
    assertTrue(consumer.processPayload(billPayload, BusinessEventNotificationConsumer.BILL_ISSUED_EVENT));
    assertFalse(consumer.processPayload(billPayload, BusinessEventNotificationConsumer.BILL_ISSUED_EVENT));
    assertTrue(consumer.processPayload(payPayload, BusinessEventNotificationConsumer.PAYMENT_SUCCEEDED_EVENT));
    assertFalse(consumer.processPayload(payPayload, BusinessEventNotificationConsumer.PAYMENT_SUCCEEDED_EVENT));
    assertTrue(consumer.processPayload(woQuotedPayload, BusinessEventNotificationConsumer.WORK_ORDER_QUOTED_EVENT));
    assertFalse(consumer.processPayload(woQuotedPayload, BusinessEventNotificationConsumer.WORK_ORDER_QUOTED_EVENT));
    assertTrue(consumer.processPayload(woCompletedPayload, BusinessEventNotificationConsumer.WORK_ORDER_COMPLETED_EVENT));
    assertFalse(consumer.processPayload(woCompletedPayload, BusinessEventNotificationConsumer.WORK_ORDER_COMPLETED_EVENT));
    assertTrue(consumer.processPayload(invIssuedPayload, BusinessEventNotificationConsumer.INVOICE_ISSUED_EVENT));
    assertFalse(consumer.processPayload(invIssuedPayload, BusinessEventNotificationConsumer.INVOICE_ISSUED_EVENT));
    assertTrue(consumer.processPayload(invRedPayload, BusinessEventNotificationConsumer.INVOICE_RED_FLUSHED_EVENT));
    assertFalse(consumer.processPayload(invRedPayload, BusinessEventNotificationConsumer.INVOICE_RED_FLUSHED_EVENT));

    assertThrows(IllegalArgumentException.class,
        () -> consumer.processPayload(billPayload, BusinessEventNotificationConsumer.AGREEMENT_SIGNED_EVENT));
    assertThrows(IllegalArgumentException.class,
        () -> consumer.processPayload("{\"eventType\":\"payment.payment.succeeded.v1\",\"eventId\":\"e\",\"tenantId\":\"10\",\"data\":{\"customerId\":0}}",
            BusinessEventNotificationConsumer.PAYMENT_SUCCEEDED_EVENT));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT COUNT(*), COUNT(DISTINCT rule_code), COUNT(DISTINCT recipient_ref_id) "
                 + "FROM notification_message WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(7, rs.getInt(1));
      assertEquals(7, rs.getInt(2));
      assertEquals(1, rs.getInt(3));
    }
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM mq_inbox WHERE tenant_id = 10")) {
      rs.next();
      assertEquals(7, rs.getInt(1));
    }
  }

  private static DataSource mysqlDuplicateCodeProxy(DataSource delegate) {
    return (DataSource) Proxy.newProxyInstance(
        BusinessEventNotificationConsumerTest.class.getClassLoader(),
        new Class<?>[] {DataSource.class},
        (p, method, args) -> {
          Object out = invoke(delegate, method, args);
          if ("getConnection".equals(method.getName()) && out instanceof Connection conn) {
            return Proxy.newProxyInstance(
                BusinessEventNotificationConsumerTest.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (cp, cm, ca) -> {
                  Object co = invoke(conn, cm, ca);
                  if ("prepareStatement".equals(cm.getName()) && co instanceof PreparedStatement ps) {
                    return Proxy.newProxyInstance(
                        BusinessEventNotificationConsumerTest.class.getClassLoader(),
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

  private static Object invoke(Object target, Method method, Object[] args) throws Exception {
    try {
      return method.invoke(target, args);
    } catch (InvocationTargetException ex) {
      Throwable cause = ex.getCause();
      if (cause instanceof Exception e) {
        throw e;
      }
      if (cause instanceof Error err) {
        throw err;
      }
      throw ex;
    }
  }
}
