package cc.ivera.alop.asset.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.asset.application.service.AssetMediaService.AddResourceMediaCmd;
import cc.ivera.alop.asset.application.service.AssetMediaService.MediaItemView;
import cc.ivera.alop.asset.application.service.AssetMediaService.PublishListingMediaCmd;
import cc.ivera.alop.asset.application.service.AssetMediaService.ReorderMediaItem;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMediaMapper;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AssetMediaServiceTest {

  private static final AtomicLong DB_SEQ = new AtomicLong(1);
  private final AtomicLong ids = new AtomicLong(5000L);
  private JdbcDataSource ds;
  private AssetMediaService service;

  @BeforeEach
  void setUp() throws Exception {
    ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_media_" + DB_SEQ.incrementAndGet() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    ds.setUser("sa");
    ds.setPassword("");
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("CREATE TABLE resource_unit (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, area DECIMAL(12,2) NULL, deleted TINYINT NOT NULL DEFAULT 0)");
      s.execute("INSERT INTO resource_unit VALUES (9001, 100, 101, 'APT-9001', '静安阳光一居', 'APARTMENT_UNIT', 58.50, 0)");
      s.execute("CREATE TABLE resource_listing_profile (resource_unit_id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, city_code VARCHAR(32) NULL, city_name VARCHAR(64) NULL, monthly_rent DECIMAL(12,2) NULL, orientation VARCHAR(32) NULL, distance_meters INT NULL, nearby_landmark VARCHAR(128) NULL, district_name VARCHAR(128) NULL, longitude DECIMAL(10,7) NULL, latitude DECIMAL(10,7) NULL, highlights VARCHAR(512) NULL, cover_file_id BIGINT NULL, cover_url VARCHAR(512) NULL, gallery_json TEXT NULL, listing_status VARCHAR(32) NOT NULL DEFAULT 'PUBLISHED', data_version BIGINT NOT NULL DEFAULT 1, updated_at TIMESTAMP NOT NULL)");
      s.execute("INSERT INTO resource_listing_profile VALUES (9001, 100, 'SHANGHAI', '上海', 5600.00, 'SOUTH', 300, '2号线静安寺站', '静安核心', 121.4450000, 31.2240000, '拎包入住', NULL, NULL, NULL, 'PUBLISHED', 1, CURRENT_TIMESTAMP)");
      s.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTs(int scale) { return new java.sql.Timestamp(System.currentTimeMillis()); }'");
      s.execute("CREATE TABLE mq_outbox (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, event_id VARCHAR(64) NOT NULL, aggregate_type VARCHAR(64) NOT NULL, aggregate_id VARCHAR(64) NOT NULL, aggregate_version INT NOT NULL, event_type VARCHAR(128) NOT NULL, event_version VARCHAR(16) NOT NULL, payload TEXT NOT NULL, status VARCHAR(32) NOT NULL, retry_count INT NOT NULL, claim_token VARCHAR(64) NULL, next_retry_at TIMESTAMP NULL, published_at TIMESTAMP NULL, created_at TIMESTAMP NOT NULL)");
      s.execute("CREATE TABLE resource_media (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, file_id BIGINT NULL, media_type VARCHAR(32) NOT NULL, room_tag VARCHAR(32) NOT NULL, public_url VARCHAR(512) NOT NULL, thumb_url VARCHAR(512) NULL, is_cover TINYINT(1) NOT NULL DEFAULT 0, sort_order INT NOT NULL DEFAULT 0, caption VARCHAR(255) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      s.execute("CREATE TABLE listing_media (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, listing_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, source_media_id BIGINT NULL, channel VARCHAR(32) NOT NULL, file_id BIGINT NULL, media_type VARCHAR(32) NOT NULL, room_tag VARCHAR(32) NOT NULL, public_url VARCHAR(512) NOT NULL, thumb_url VARCHAR(512) NULL, is_cover TINYINT(1) NOT NULL DEFAULT 0, sort_order INT NOT NULL DEFAULT 0, caption VARCHAR(255) NULL, watermarked TINYINT(1) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(AssetMediaMapper.class), List.of("mapper/AssetMediaMapper.xml"));
    var providerFactory = InternalEventContext.class.getDeclaredMethod("provider", String.class);
    providerFactory.setAccessible(true);
    InternalEventContext.Provider provider = (InternalEventContext.Provider) providerFactory.invoke(null, "alop-asset");
    service = new AssetMediaService(
        ssf,
        ids::incrementAndGet,
        Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC),
        new JdbcOutboxStore(),
        provider);
  }

  @Test
  void mediaLifecycle_setsCoverReordersPublishesAndSyncsProfileSnapshot() throws Exception {
    MediaItemView first = service.addResourceMedia(100L, 9001L, new AddResourceMediaCmd(
        101L, 701L, "IMAGE", "LIVING", "http://rustfs/pub/living.jpg", null, false, null, "阳光客厅"));
    MediaItemView second = service.addResourceMedia(100L, 9001L, new AddResourceMediaCmd(
        101L, 702L, "FLOOR_PLAN", "FLOOR_PLAN", "http://rustfs/pub/plan.jpg", null, false, null, "户型图"));
    assertTrue(first.isCover());

    service.setCover(100L, 9001L, second.id());
    List<MediaItemView> reordered = service.reorder(100L, 9001L, List.of(
        new ReorderMediaItem(second.id(), 1, "FLOOR_PLAN", "精选户型图"),
        new ReorderMediaItem(first.id(), 2, "LIVING", "朝南客厅")));
    assertEquals(second.id(), reordered.get(0).id());
    assertTrue(reordered.get(0).isCover());

    List<MediaItemView> published = service.publishToListing(100L, 9001L, new PublishListingMediaCmd(9001L, "MINIAPP", true));
    assertEquals(2, published.size());
    assertTrue(published.get(0).watermarked());
    assertEquals("MINIAPP", published.get(0).channel());

    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
         ResultSet rs = s.executeQuery("SELECT cover_url, gallery_json FROM resource_listing_profile WHERE resource_unit_id=9001")) {
      assertTrue(rs.next());
      assertEquals("http://rustfs/pub/plan.jpg", rs.getString("cover_url"));
      assertTrue(rs.getString("gallery_json").contains("精选户型图"));
    }

    // Verify Outbox atomically captured asset.listing.published.v1 with fresh coverUrl and monotonic version
    ObjectMapper mapper = new ObjectMapper();
    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
         ResultSet rs = s.executeQuery("SELECT event_type, aggregate_version, payload FROM mq_outbox ORDER BY id DESC LIMIT 1")) {
      assertTrue(rs.next());
      assertEquals("asset.listing.published.v1", rs.getString("event_type"));
      JsonNode payload = mapper.readTree(rs.getString("payload"));
      assertEquals("http://rustfs/pub/plan.jpg", payload.path("data").path("coverUrl").asText());
      assertEquals("SHANGHAI", payload.path("data").path("cityCode").asText());
      assertEquals(rs.getInt("aggregate_version"), payload.path("aggregateVersion").asInt());
    }

    // Ensure OFFLINE listing is never resurrected via media updates
    int outboxCountBefore;
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("UPDATE resource_listing_profile SET listing_status='OFFLINE' WHERE resource_unit_id=9001");
      try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM mq_outbox")) {
        assertTrue(rs.next());
        outboxCountBefore = rs.getInt(1);
      }
    }
    service.publishToListing(100L, 9001L, new PublishListingMediaCmd(9001L, "WEB", false));
    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
         ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM mq_outbox")) {
      assertTrue(rs.next());
      assertEquals(outboxCountBefore, rs.getInt(1));
    }

    List<MediaItemView> afterDelete = service.softDelete(100L, 9001L, second.id());
    assertEquals(1, afterDelete.size());
    assertTrue(afterDelete.get(0).isCover());
  }

  @Test
  void publishAndReorderWithoutPreexistingListingProfile_initializesOfflineGuardRowAndSerializesCleanly()
      throws Exception {
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("INSERT INTO resource_unit VALUES (9002, 100, 101, 'APT-9002', '无档案新房源', 'APARTMENT_UNIT', 45.00, 0)");
    }

    MediaItemView m1 = service.addResourceMedia(100L, 9002L, new AddResourceMediaCmd(
        101L, 801L, "IMAGE", "BEDROOM", "http://rustfs/pub/bed1.jpg", null, false, null, "主卧"));
    MediaItemView m2 = service.addResourceMedia(100L, 9002L, new AddResourceMediaCmd(
        101L, 802L, "IMAGE", "KITCHEN", "http://rustfs/pub/kit1.jpg", null, false, null, "厨房"));

    // Reverse mediaId order input verifies canonical ascending mediaId update ordering
    List<MediaItemView> reordered = service.reorder(100L, 9002L, List.of(
        new ReorderMediaItem(m2.id(), 1, "KITCHEN", "明厨"),
        new ReorderMediaItem(m1.id(), 2, "BEDROOM", "南向主卧")));
    assertEquals(2, reordered.size());

    List<MediaItemView> published = service.publishToListing(
        100L, 9002L, new PublishListingMediaCmd(9002L, "MINIAPP", true));
    assertEquals(2, published.size());

    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
         ResultSet rs = s.executeQuery(
             "SELECT listing_status, data_version, cover_url FROM resource_listing_profile WHERE resource_unit_id=9002")) {
      assertTrue(rs.next());
      assertEquals("OFFLINE", rs.getString("listing_status"));
      assertTrue(rs.getLong("data_version") >= 4L);
      assertEquals("http://rustfs/pub/bed1.jpg", rs.getString("cover_url"));
    }
  }
}
