package cc.ivera.alop.ap.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.ap.application.service.ApPayableService;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OwnerSettlementAndWithdrawConsumersTest {

  @Test
  void consumesOwnerSettlementApprovedAndSettlesBatchedPayablesViaWithdrawReceipt() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:ap_os_wd_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload CLOB NOT NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(64) NULL, claimed_at TIMESTAMP NULL, lease_until TIMESTAMP NULL, last_error VARCHAR(1024) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE payable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payable_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, original_amount DECIMAL(18,2) NOT NULL, adjustment_amount DECIMAL(18,2) NOT NULL, payable_amount DECIMAL(18,2) NOT NULL, paid_amount DECIMAL(18,2) NOT NULL, outstanding_amount DECIMAL(18,2) NOT NULL, due_date DATE NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, UNIQUE KEY uk_payable_source (tenant_id, source_type, source_id))");
      st.execute("CREATE TABLE payment_request (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, request_no VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, requested_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE payment_request_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payment_request_id BIGINT NOT NULL, payable_id BIGINT NOT NULL, amount DECIMAL(18,2) NOT NULL)");
      st.execute("CREATE TABLE payout_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, payout_no VARCHAR(64) NOT NULL, request_id BIGINT NOT NULL, channel VARCHAR(64) NOT NULL, provider_request_no VARCHAR(128) NOT NULL, provider_status VARCHAR(32) NOT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, unknown_since TIMESTAMP NULL, last_query_at TIMESTAMP NULL, query_count INT NOT NULL DEFAULT 0, version INT NOT NULL DEFAULT 0, reservation_held TINYINT NOT NULL DEFAULT 1, late_success TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot VARCHAR(4000) NULL, after_snapshot VARCHAR(4000) NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
    }

    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-ap");
    SnowflakeIdGenerator sfIds = new SnowflakeIdGenerator(15);
    AtomicLong seq = new AtomicLong(500L);
    Clock clock = Clock.fixed(Instant.parse("2026-12-29T08:00:00Z"), ZoneOffset.UTC);

    // 1. Owner Settlement Approved -> AP Payable (idempotent)
    OwnerSettlementBatchApprovedConsumer osConsumer = new OwnerSettlementBatchApprovedConsumer(
        compatDs, new JdbcInboxDeduplicator(sfIds), provider, seq::incrementAndGet, clock);
    String osPayload = "{\"eventId\":\"evt-os-1\",\"eventType\":\"owner-settlement.statement.approved.v1\","
        + "\"eventVersion\":\"1.0\",\"tenantId\":100,\"aggregateVersion\":1,"
        + "\"data\":{\"settlementBatchId\":88001,\"ownerId\":77001,\"payableAmount\":12000.00,\"currency\":\"CNY\",\"dueDate\":\"2027-01-15\"}}";
    assertTrue(osConsumer.processPayload(osPayload));
    assertFalse(osConsumer.processPayload(osPayload));

    ApPayableService apService = new ApPayableService(compatDs, seq::incrementAndGet, clock, new JdbcAuditLogWriter(seq::incrementAndGet));
    apService.setOutboxSupport(new JdbcOutboxStore(), provider);
    List<ApPayableService.PayableView> payables = apService.listPayables(100L, 77001L, "OPEN");
    assertEquals(1, payables.size());
    ApPayableService.PayableView osPayable = payables.get(0);
    assertEquals("AP-OSB-88001", osPayable.payableNo());
    assertEquals(new BigDecimal("12000.00"), osPayable.payableAmount());

    // Add second payable for same supplier to verify batched payment_request
    long secondPayableId = apService.createPayable(
        100L, "AP-SUP-88002", 77001L, "SERVICE_CONTRACT", 88002L, "CNY",
        new BigDecimal("2500.00"), LocalDate.of(2027, 1, 20));
    ApPayableService.PaymentRequestView req = apService.createPaymentRequest(
        100L, "CNY", List.of(
            new ApPayableService.PaymentRequestItemCmd(osPayable.id(), new BigDecimal("12000.00")),
            new ApPayableService.PaymentRequestItemCmd(secondPayableId, new BigDecimal("2500.00"))));
    assertEquals(new BigDecimal("14500.00"), req.requestedAmount());

    // 2. Payment Withdraw Succeeded -> settles payment_request, BOTH payables, payout_order receipt, and emits ap.payout.completed.v1
    WithdrawSucceededConsumer wdConsumer = new WithdrawSucceededConsumer(
        compatDs, new JdbcInboxDeduplicator(sfIds), provider, apService);
    String wdPayload = "{\"eventId\":\"evt-wd-1\",\"eventType\":\"payment.withdraw.succeeded.v1\","
        + "\"eventVersion\":\"1.0\",\"tenantId\":\"100\",\"aggregateVersion\":1,"
        + "\"data\":{\"withdrawId\":91001,\"withdrawNo\":\"AP-WD-" + req.id() + "\",\"sourceType\":\"OWNER_SETTLEMENT\","
        + "\"sourceId\":" + req.id() + ",\"channel\":\"BANK_FALLBACK\",\"amount\":\"14500.00\",\"currency\":\"CNY\","
        + "\"providerBillNo\":\"BANK-RCP-88001\"}}";
    assertTrue(wdConsumer.processPayload(wdPayload));
    assertFalse(wdConsumer.processPayload(wdPayload));

    assertEquals(new BigDecimal("0.00"), apService.findOutstanding(100L, osPayable.id()));
    assertEquals(new BigDecimal("0.00"), apService.findOutstanding(100L, secondPayableId));
    assertEquals("EXECUTED", apService.listPaymentRequests(100L, "EXECUTED").get(0).status());

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      try (ResultSet rs = st.executeQuery("SELECT payout_no, provider_request_no, status, amount FROM payout_order WHERE tenant_id=100")) {
        assertTrue(rs.next());
        assertEquals("AP-WD-" + req.id(), rs.getString(1));
        assertEquals("BANK-RCP-88001", rs.getString(2));
        assertEquals("SUCCEEDED", rs.getString(3));
        assertEquals(new BigDecimal("14500.00"), rs.getBigDecimal(4));
      }
      try (ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id=100")) {
        assertTrue(rs.next());
        assertEquals("ap.payout.completed.v1", rs.getString(1));
        assertTrue(rs.getString(2).contains("\"sourceType\":\"OWNER_SETTLEMENT\""));
        assertTrue(rs.getString(2).contains("\"sourceId\":88001"));
        assertTrue(rs.getString(2).contains("\"providerBillNo\":\"BANK-RCP-88001\""));
      }
    }
  }

  private static DataSource mysqlDupProxy(DataSource delegate) {
    return (DataSource) Proxy.newProxyInstance(
        DataSource.class.getClassLoader(),
        new Class<?>[]{DataSource.class},
        (proxy, method, args) -> {
          Object res = invoke(delegate, method, args);
          if ("getConnection".equals(method.getName()) && res instanceof Connection conn) {
            return wrapConnection(conn);
          }
          return res;
        });
  }

  private static Connection wrapConnection(Connection delegate) {
    return (Connection) Proxy.newProxyInstance(
        Connection.class.getClassLoader(),
        new Class<?>[]{Connection.class},
        (proxy, method, args) -> {
          Object res = invoke(delegate, method, args);
          if ("prepareStatement".equals(method.getName()) && res instanceof PreparedStatement ps) {
            return wrapPreparedStatement(ps);
          }
          return res;
        });
  }

  private static PreparedStatement wrapPreparedStatement(PreparedStatement delegate) {
    return (PreparedStatement) Proxy.newProxyInstance(
        PreparedStatement.class.getClassLoader(),
        new Class<?>[]{PreparedStatement.class},
        (proxy, method, args) -> {
          try {
            return method.invoke(delegate, args);
          } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof SQLException sqlEx && sqlEx.getErrorCode() == 23505) {
              throw new SQLException(sqlEx.getMessage(), "23000", 1062, sqlEx);
            }
            throw cause;
          }
        });
  }

  private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
    try {
      return method.invoke(target, args);
    } catch (InvocationTargetException ex) {
      throw ex.getCause();
    }
  }
}
