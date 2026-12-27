package cc.ivera.alop.asset.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.asset.application.service.AssetMediaService.AddResourceMediaCmd;
import cc.ivera.alop.asset.application.service.AssetMediaService.MediaItemView;
import cc.ivera.alop.asset.application.service.AssetMediaService.PublishListingMediaCmd;
import cc.ivera.alop.asset.application.service.AssetMediaService.ReorderMediaItem;
import cc.ivera.alop.asset.infrastructure.persistence.mapper.AssetMediaMapper;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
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
      s.execute("CREATE TABLE resource_listing_profile (resource_unit_id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, cover_file_id BIGINT NULL, cover_url VARCHAR(512) NULL, gallery_json TEXT NULL, data_version BIGINT NOT NULL DEFAULT 1, updated_at TIMESTAMP NOT NULL)");
      s.execute("INSERT INTO resource_listing_profile VALUES (9001, 100, NULL, NULL, NULL, 1, CURRENT_TIMESTAMP)");
      s.execute("CREATE TABLE resource_media (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, file_id BIGINT NULL, media_type VARCHAR(32) NOT NULL, room_tag VARCHAR(32) NOT NULL, public_url VARCHAR(512) NOT NULL, thumb_url VARCHAR(512) NULL, is_cover TINYINT(1) NOT NULL DEFAULT 0, sort_order INT NOT NULL DEFAULT 0, caption VARCHAR(255) NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      s.execute("CREATE TABLE listing_media (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, listing_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, source_media_id BIGINT NULL, channel VARCHAR(32) NOT NULL, file_id BIGINT NULL, media_type VARCHAR(32) NOT NULL, room_tag VARCHAR(32) NOT NULL, public_url VARCHAR(512) NOT NULL, thumb_url VARCHAR(512) NULL, is_cover TINYINT(1) NOT NULL DEFAULT 0, sort_order INT NOT NULL DEFAULT 0, caption VARCHAR(255) NULL, watermarked TINYINT(1) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }
    SqlSessionFactory ssf = MybatisSqlSessionFactoryHelper.build(
        ds, List.of(AssetMediaMapper.class), List.of("mapper/AssetMediaMapper.xml"));
    service = new AssetMediaService(
        ssf, ids::incrementAndGet, Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC));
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

    List<MediaItemView> afterDelete = service.softDelete(100L, 9001L, second.id());
    assertEquals(1, afterDelete.size());
    assertTrue(afterDelete.get(0).isCover());
  }
}
