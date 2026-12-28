package cc.ivera.alop.asset.interfaces.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMapper;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.inbox.JdbcInboxDeduplicator;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

public class PrelistingPublishedConsumerTest {

  public static Timestamp utcNow(int precision) {
    return Timestamp.from(Instant.now());
  }

  private static InternalEventContext.Provider provider() throws Exception {
    Method m = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    m.setAccessible(true);
    return (InternalEventContext.Provider) m.invoke(null, "alop-asset");
  }

  @Test
  void updatesResourceListingProfilePrelistingFieldsIdempotently() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:assetpre_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"cc.ivera.alop.asset.interfaces.mq.PrelistingPublishedConsumerTest.utcNow\"");
      st.execute("CREATE TABLE mq_inbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, consumer_group VARCHAR(128) NOT NULL, event_id VARCHAR(128) NOT NULL, aggregate_version BIGINT NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, processed_at TIMESTAMP NULL, created_at TIMESTAMP NULL, UNIQUE (tenant_id, consumer_group, event_id))");
      st.execute("CREATE TABLE resource_listing_profile (resource_unit_id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, data_version BIGINT NOT NULL DEFAULT 1, prelisted TINYINT NOT NULL DEFAULT 0, prelisting_no VARCHAR(64) NULL, prelist_available_from DATE NULL, prelist_asking_rent DECIMAL(18,2) NULL, prelist_incumbent_can_bid TINYINT NOT NULL DEFAULT 0)");
      st.execute("INSERT INTO resource_listing_profile VALUES (9001, 100, 3, 0, NULL, NULL, NULL, 0)");
    }

    SqlSessionFactory sf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(AssetMapper.class), List.of("mapper/AssetMapper.xml"));
    PrelistingPublishedConsumer consumer = new PrelistingPublishedConsumer(
        ds, sf, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(21)), provider());

    String json = "{\"eventId\":\"evt-apre-1\",\"eventType\":\"agreement.prelisting.published.v1\","
        + "\"tenantId\":\"100\",\"aggregateVersion\":0,\"data\":{"
        + "\"prelistingId\":888,\"listingNo\":\"PRE-988003-888\",\"resourceUnitId\":9001,"
        + "\"askingMonthlyRent\":\"10500.00\",\"availableFromDate\":\"2027-01-01\",\"incumbentCanBid\":true}}";

    assertTrue(consumer.processPayload(json));
    assertFalse(consumer.processPayload(json));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT prelisted, prelisting_no, prelist_available_from, prelist_incumbent_can_bid, data_version FROM resource_listing_profile WHERE resource_unit_id = 9001")) {
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
      assertEquals("PRE-988003-888", rs.getString(2));
      assertEquals("2027-01-01", rs.getDate(3).toString());
      assertEquals(1, rs.getInt(4));
      assertEquals(4L, rs.getLong(5));
    }

    // Consume prelisting closed event -> resets flags & increments data_version
    PrelistingClosedConsumer closedConsumer = new PrelistingClosedConsumer(
        ds, new JdbcInboxDeduplicator(new SnowflakeIdGenerator(22)), provider());
    String closeJson = "{\"eventId\":\"evt-apre-close-1\",\"eventType\":\"agreement.prelisting.closed.v1\","
        + "\"tenantId\":\"100\",\"aggregateVersion\":1,\"data\":{"
        + "\"prelistingId\":888,\"listingNo\":\"PRE-988003-888\",\"resourceUnitId\":9001,\"closeReason\":\"CANCELLED\"}}";
    assertTrue(closedConsumer.processPayload(closeJson));
    assertFalse(closedConsumer.processPayload(closeJson));

    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         ResultSet rs = st.executeQuery(
             "SELECT prelisted, prelisting_no, prelist_available_from, prelist_incumbent_can_bid, data_version FROM resource_listing_profile WHERE resource_unit_id = 9001")) {
      assertTrue(rs.next());
      assertEquals(0, rs.getInt(1));
      assertEquals(null, rs.getString(2));
      assertEquals(null, rs.getDate(3));
      assertEquals(0, rs.getInt(4));
      assertEquals(5L, rs.getLong(5));
    }
  }
}
