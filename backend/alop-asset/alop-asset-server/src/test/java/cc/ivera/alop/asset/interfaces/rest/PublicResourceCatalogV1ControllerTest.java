package cc.ivera.alop.asset.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cc.ivera.alop.asset.application.service.AssetHierarchyService;
import cc.ivera.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PublicResourceCatalogV1ControllerTest {

  private final ObjectMapper mapper = new ObjectMapper();

  private static JdbcDataSource setupDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:pub_cat_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE asset (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_code VARCHAR(64) NOT NULL,
            asset_name VARCHAR(128) NOT NULL, asset_type VARCHAR(32) NOT NULL,
            ownership_type VARCHAR(32) NOT NULL, operation_mode VARCHAR(32) NOT NULL,
            status VARCHAR(32) NOT NULL, management_team_id BIGINT NULL,
            created_by BIGINT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            version INT NOT NULL DEFAULT 0, deleted TINYINT NOT NULL DEFAULT 0
          )
          """);
      st.execute("""
          CREATE TABLE resource_unit (
            id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            asset_id BIGINT NOT NULL,
            space_id BIGINT NULL,
            resource_code VARCHAR(64) NOT NULL,
            resource_name VARCHAR(128) NOT NULL,
            resource_type VARCHAR(32) NOT NULL,
            area DECIMAL(12,2) NULL,
            capacity INT NULL,
            rentable TINYINT NOT NULL DEFAULT 1,
            sellable TINYINT NOT NULL DEFAULT 0,
            physical_status VARCHAR(32) NOT NULL,
            sale_status VARCHAR(32) NOT NULL,
            version INT NOT NULL DEFAULT 0,
            deleted TINYINT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE resource_listing_profile (
            resource_unit_id BIGINT PRIMARY KEY,
            tenant_id BIGINT NOT NULL,
            city_code VARCHAR(32) NULL,
            city_name VARCHAR(64) NULL,
            monthly_rent DECIMAL(12,2) NULL,
            orientation VARCHAR(32) NULL,
            distance_meters INT NULL,
            nearby_landmark VARCHAR(128) NULL,
            district_name VARCHAR(128) NULL,
            longitude DECIMAL(10,7) NULL,
            latitude DECIMAL(10,7) NULL,
            highlights VARCHAR(512) NULL,
            cover_url VARCHAR(512) NULL,
            gallery_json TEXT NULL,
            prelisted TINYINT NOT NULL DEFAULT 0,
            prelisting_no VARCHAR(64) NULL,
            prelist_available_from DATE NULL,
            prelist_asking_rent DECIMAL(18,2) NULL,
            prelist_incumbent_can_bid TINYINT NOT NULL DEFAULT 0,
            listing_status VARCHAR(32) NOT NULL DEFAULT 'PUBLISHED',
            data_version BIGINT NOT NULL DEFAULT 1,
            updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("INSERT INTO asset (id, tenant_id, asset_code, asset_name, asset_type, ownership_type, operation_mode, status) VALUES (1, 100, 'BLDG-1', '云杉雅寓', 'APARTMENT', 'OWNED', 'SELF_OPERATED', 'ACTIVE')");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, area, capacity, rentable, sellable, physical_status, sale_status) VALUES (101, 100, 1, 'SUITE-101', '阳光精装南向一居', 'APARTMENT_UNIT', 58.50, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE')");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, area, capacity, rentable, sellable, physical_status, sale_status) VALUES (103, 100, 1, 'SUITE-103', '高层南北通透两居', 'APARTMENT_UNIT', 95.00, 4, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE')");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, area, capacity, rentable, sellable, physical_status, sale_status) VALUES (102, 100, 1, 'PRIVATE-102', '内部自用机房', 'OFFICE_UNIT', 40.00, 2, 0, 0, 'FROZEN', 'NOT_FOR_SALE')");
      st.execute("INSERT INTO resource_unit (id, tenant_id, asset_id, resource_code, resource_name, resource_type, area, capacity, rentable, sellable, physical_status, sale_status) VALUES (201, 200, 2, 'OTHER-201', '他域房源', 'APARTMENT_UNIT', 68.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE')");
      st.execute("INSERT INTO resource_listing_profile (resource_unit_id, tenant_id, city_code, city_name, monthly_rent, orientation, distance_meters, nearby_landmark, district_name, longitude, latitude, highlights) VALUES (101, 100, 'SHANGHAI', '上海', 5200.00, 'SOUTH', 300, '2号线静安寺站', '静安核心', 121.4450000, 31.2240000, '拎包入住,全景落地窗')");
      st.execute("INSERT INTO resource_listing_profile (resource_unit_id, tenant_id, city_code, city_name, monthly_rent, orientation, distance_meters, nearby_landmark, district_name, longitude, latitude, highlights) VALUES (103, 100, 'SHANGHAI', '上海', 9200.00, 'NORTH_SOUTH', 1200, '11号线徐家汇站', '徐家汇', 121.4370000, 31.1950000, '南北通透,双阳台')");
      st.execute("INSERT INTO resource_listing_profile (resource_unit_id, tenant_id, city_code, city_name, monthly_rent, orientation, distance_meters, nearby_landmark, district_name, highlights) VALUES (201, 200, 'BEIJING', '北京', 4000.00, 'SOUTH', 150, '他域地铁', '他域', '他域')");
    }
    return ds;
  }

  @Test
  void failsClosedWith503WhenCatalogTenantIdNotConfigured() throws Exception {
    JdbcDataSource ds = setupDb();
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicResourceCatalogV1Controller(ds, 0L)).build();

    MvcResult listRes = mvc.perform(get("/api/app/v1/public/resources").header("X-Tenant-Id", "100"))
        .andExpect(status().isServiceUnavailable())
        .andReturn();
    assertEquals("PUBLIC_CATALOG_NOT_CONFIGURED", mapper.readTree(listRes.getResponse().getContentAsString()).path("code").asText());

    mvc.perform(get("/api/app/v1/public/resources/detail").param("id", "101").header("X-Tenant-Id", "100"))
        .andExpect(status().isServiceUnavailable());

    mvc.perform(get("/api/app/v1/public/resources/cities").header("X-Tenant-Id", "100"))
        .andExpect(status().isServiceUnavailable());
  }

  @Test
  void filtersByPriceOrientationDistanceAndSupportsAdminPublishProfile() throws Exception {
    JdbcDataSource ds = setupDb();
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new PublicResourceCatalogV1Controller(ds, 100L)).build();

    // 1. Price + orientation + distance filter returns only SUITE-101
    MvcResult filtered = mvc.perform(get("/api/app/v1/public/resources")
            .header("X-Tenant-Id", "200")
            .param("priceMin", "4000")
            .param("priceMax", "6500")
            .param("orientation", "SOUTH")
            .param("maxDistanceMeters", "500")
            .param("sortBy", "PRICE_ASC"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode json = mapper.readTree(filtered.getResponse().getContentAsString());
    assertEquals("0", json.path("code").asText());
    assertEquals(1, json.path("data").size());
    assertEquals("SUITE-101", json.path("data").get(0).path("resourceCode").asText());
    assertEquals(5200, json.path("data").get(0).path("monthlyRent").asInt());
    assertEquals("SOUTH", json.path("data").get(0).path("orientation").asText());
    assertEquals(300, json.path("data").get(0).path("distanceMeters").asInt());

    // 2. Geo-coordinate Haversine RANGE filter (1000m - 2000m) from Jing'an Temple (31.224, 121.445)
    // Add APT-501 at ~1520m (31.216, 121.458); SUITE-101 is ~0m (excluded <1000m), SUITE-103 is ~3310m (excluded >2000m)
    AssetHierarchyService svc = new AssetHierarchyService(
        new JdbcAssetRepository(ds), new AtomicLong(500L)::incrementAndGet, Clock.systemUTC());
    var unit = svc.createResourceUnit(
        100L, 1L, null, "APT-501", "新发布东南景观房", "APARTMENT_UNIT",
        new BigDecimal("72.00"), 2, true, false,
        new AssetHierarchyService.ListingProfileCmd(
            "SHANGHAI", "上海市",
            new BigDecimal("6100.00"), "SOUTHEAST", 450,
            "10号线陕西南路站", "淮海中路",
            new BigDecimal("121.4580000"), new BigDecimal("31.2160000"), "精装,近地铁"));
    svc.createResourceUnit(
        100L, 1L, null, "APT-BJ-1", "国贸轻奢一居", "APARTMENT_UNIT",
        new BigDecimal("64.00"), 2, true, false,
        new AssetHierarchyService.ListingProfileCmd(
            null, "北京",
            new BigDecimal("6800.00"), "SOUTH", 320,
            "10号线国贸站", "国贸CBD",
            new BigDecimal("116.4618000"), new BigDecimal("39.9088000"), "国贸直达"));

    MvcResult geoRangeRes = mvc.perform(get("/api/app/v1/public/resources")
            .param("city", "上海")
            .param("userLat", "31.2240")
            .param("userLng", "121.4450")
            .param("locationAddress", "静安寺地铁站")
            .param("minDistanceMeters", "1000")
            .param("maxDistanceMeters", "2000")
            .param("sortBy", "DISTANCE_ASC"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode geoJson = mapper.readTree(geoRangeRes.getResponse().getContentAsString());
    assertEquals(1, geoJson.path("data").size());
    assertEquals("APT-501", geoJson.path("data").get(0).path("resourceCode").asText());
    assertEquals("SHANGHAI", geoJson.path("data").get(0).path("cityCode").asText());
    assertEquals("上海", geoJson.path("data").get(0).path("cityName").asText());
    assertEquals("USER_LOCATION", geoJson.path("data").get(0).path("distanceSource").asText());
    assertEquals("静安寺地铁站", geoJson.path("data").get(0).path("referenceLocation").asText());

    // 3. City filter for Beijing & public cities aggregation
    MvcResult bjRes = mvc.perform(get("/api/app/v1/public/resources").param("city", "北京市"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode bjJson = mapper.readTree(bjRes.getResponse().getContentAsString());
    assertEquals(1, bjJson.path("data").size());
    assertEquals("APT-BJ-1", bjJson.path("data").get(0).path("resourceCode").asText());
    assertEquals("BEIJING", bjJson.path("data").get(0).path("cityCode").asText());
    assertEquals("北京", bjJson.path("data").get(0).path("cityName").asText());

    MvcResult citiesRes = mvc.perform(get("/api/app/v1/public/resources/cities"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode citiesJson = mapper.readTree(citiesRes.getResponse().getContentAsString()).path("data");
    assertEquals(2, citiesJson.size());
    assertEquals("SHANGHAI", citiesJson.get(0).path("cityCode").asText());
    assertEquals(3, citiesJson.get(0).path("listingCount").asInt());
    assertEquals("BEIJING", citiesJson.get(1).path("cityCode").asText());
    assertEquals(1, citiesJson.get(1).path("listingCount").asInt());

    MvcResult detailRes = mvc.perform(get("/api/app/v1/public/resources/detail").param("id", String.valueOf(unit.id())))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode dJson = mapper.readTree(detailRes.getResponse().getContentAsString()).path("data");
    assertEquals("APT-501", dJson.path("resourceCode").asText());
    assertEquals("SOUTHEAST", dJson.path("orientation").asText());
    assertEquals(6100, dJson.path("monthlyRent").asInt());
    assertEquals(450, dJson.path("distanceMeters").asInt());

    // 4. Non-rentable and cross-tenant units return 404
    mvc.perform(get("/api/app/v1/public/resources/detail").param("id", "102")).andExpect(status().isNotFound());
    mvc.perform(get("/api/app/v1/public/resources/detail").param("id", "201")).andExpect(status().isNotFound());

    // 5. Logical offline increments data_version and excludes listing from catalog & city count
    var offlined = svc.offlineListing(100L, unit.id());
    assertEquals("OFFLINE", offlined.listingStatus());
    assertEquals(2L, offlined.dataVersion());
    MvcResult afterOfflineCities = mvc.perform(get("/api/app/v1/public/resources/cities"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode afterCities = mapper.readTree(afterOfflineCities.getResponse().getContentAsString()).path("data");
    assertEquals(2, afterCities.get(0).path("listingCount").asInt());
  }
}
