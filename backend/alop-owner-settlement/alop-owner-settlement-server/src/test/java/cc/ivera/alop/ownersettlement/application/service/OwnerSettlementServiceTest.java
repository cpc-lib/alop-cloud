package cc.ivera.alop.ownersettlement.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.ownersettlement.interfaces.mq.ApPayoutCompletedConsumer;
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
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class OwnerSettlementServiceTest {

  @Test
  void approvesOwnerSettlementBatchWithOptimisticCasOutboxAndSettlesOnPayoutEvent() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:own_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE property_owner (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, owner_no VARCHAR(64) NOT NULL, owner_type VARCHAR(32) NOT NULL, owner_name VARCHAR(256) NOT NULL, tax_no VARCHAR(128), status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE owner_settlement_batch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, batch_no VARCHAR(64) NOT NULL, owner_id BIGINT NOT NULL, period_start DATE NOT NULL, period_end DATE NOT NULL, gross_eligible_amount DECIMAL(18,2) NOT NULL, deduction_amount DECIMAL(18,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload CLOB NOT NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP NULL, claim_token VARCHAR(64) NULL, claimed_at TIMESTAMP NULL, lease_until TIMESTAMP NULL, last_error VARCHAR(1024) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NULL)");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
    }

    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider =
        (InternalEventContext.Provider) factory.invoke(null, "alop-owner-settlement");

    OwnerSettlementService service = new OwnerSettlementService(compatDs, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    service.setOutboxSupport(new JdbcOutboxStore(), provider);
    OwnerSettlementService.PropertyOwnerView owner = service.createPropertyOwner(10L, null, "COMPANY", "Landmark Properties", "TAX-OWN-1");
    assertEquals(1, service.listPropertyOwners(10L).size());

    OwnerSettlementService.OwnerSettlementBatchView batch = service.createSettlementBatch(
        10L, "OWN-202612", owner.id(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
        new BigDecimal("10000.00"), new BigDecimal("1500.00"), "CNY");
    assertEquals(1, service.listSettlementBatches(10L, owner.id(), "DRAFT").size());
    assertThrows(BusinessException.class, () -> service.approveBatch(10L, batch.id(), 99));
    service.approveBatch(10L, batch.id(), 0);
    assertEquals("APPROVED", service.findBatchStatus(10L, batch.id()));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT event_type, payload FROM mq_outbox WHERE tenant_id=10")) {
      assertTrue(rs.next());
      assertEquals("owner-settlement.statement.approved.v1", rs.getString(1));
      assertTrue(rs.getString(2).contains("\"settlementBatchId\":" + batch.id()));
      assertTrue(rs.getString(2).contains("\"payableAmount\":8500.00"));
    }

    ApPayoutCompletedConsumer consumer = new ApPayoutCompletedConsumer(
        compatDs, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(31)), provider, Clock.systemUTC());
    String completedPayload = "{\"eventId\":\"evt-ap-done-1\",\"eventType\":\"ap.payout.completed.v1\","
        + "\"eventVersion\":\"1.0\",\"tenantId\":\"10\",\"aggregateVersion\":2,"
        + "\"data\":{\"sourceType\":\"OWNER_SETTLEMENT\",\"sourceId\":" + batch.id()
        + ",\"payableId\":999,\"withdrawNo\":\"AP-WD-1\",\"providerBillNo\":\"BANK-RCP-1\",\"amount\":\"8500.00\",\"currency\":\"CNY\"}}";
    assertTrue(consumer.processPayload(completedPayload));
    assertFalse(consumer.processPayload(completedPayload));
    assertEquals("SETTLED", service.findBatchStatus(10L, batch.id()));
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
