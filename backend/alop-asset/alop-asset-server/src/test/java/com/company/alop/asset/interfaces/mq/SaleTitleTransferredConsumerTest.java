package com.company.alop.asset.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.company.alop.framework.common.id.SnowflakeIdGenerator;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.inbox.JdbcInboxDeduplicator;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class SaleTitleTransferredConsumerTest {

  @Test
  void marksResourceUnitSoldIdempotentlyOnTitleTransferredEvent() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_txf_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_version BIGINT NULL, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, UNIQUE KEY uk_inbox(tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE asset (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_code VARCHAR(64) NOT NULL, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE resource_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, space_id BIGINT NULL, resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, area DECIMAL(12,2) NULL, capacity INT NULL, rentable TINYINT NOT NULL, sellable TINYINT NOT NULL, physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO asset VALUES (50, 10, 'AST-50', 0)");
      st.execute("INSERT INTO resource_unit VALUES (101, 10, 50, NULL, 'U-101', 'Unit 101', 'HOUSE', 90.00, NULL, 1, 1, 'AVAILABLE', 'SALE_RESERVED', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }
    DataSource compatDs = mysqlDupProxy(ds);
    Method factory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    factory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) factory.invoke(null, "alop-asset");
    SnowflakeIdGenerator ids = new SnowflakeIdGenerator(16);
    AssetHierarchyService svc = new AssetHierarchyService(
        new JdbcAssetRepository(compatDs), new AtomicLong(500L)::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC));
    SaleTitleTransferredConsumer consumer = new SaleTitleTransferredConsumer(
        compatDs, new JdbcInboxDeduplicator(ids), provider, svc);

    String payload = "{\"eventId\":\"evt-txf-1\",\"eventType\":\"sales.title.transferred.v1\",\"tenantId\":\"10\","
        + "\"aggregateVersion\":1,\"data\":{\"resourceUnitId\":101,\"contractNo\":\"SC-001\",\"buyerCustomerId\":300}}";
    assertTrue(consumer.processPayload(payload));
    assertFalse(consumer.processPayload(payload));

    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery("SELECT sale_status, version FROM resource_unit WHERE id=101")) {
      assertTrue(rs.next());
      assertEquals("SOLD", rs.getString(1));
      assertEquals(1, rs.getInt(2));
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
