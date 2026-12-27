package cc.ivera.alop.asset.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppResourceV1ControllerTest {

  @Test
  void listsRentableResourcesWithPriceOrientationDistanceFiltersScopedByTenant() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_res_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE resource_unit ("
          + "id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, space_id BIGINT NULL, "
          + "resource_code VARCHAR(64) NOT NULL, resource_name VARCHAR(128) NOT NULL, resource_type VARCHAR(32) NOT NULL, "
          + "area DECIMAL(12,2) NULL, capacity INT NULL, rentable TINYINT NOT NULL DEFAULT 1, sellable TINYINT NOT NULL DEFAULT 0, "
          + "physical_status VARCHAR(32) NOT NULL, sale_status VARCHAR(32) NOT NULL, deleted TINYINT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE resource_listing_profile ("
          + "resource_unit_id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, city_code VARCHAR(32) NULL, "
          + "city_name VARCHAR(64) NULL, monthly_rent DECIMAL(12,2) NULL, "
          + "orientation VARCHAR(32) NULL, distance_meters INT NULL, nearby_landmark VARCHAR(128) NULL, "
          + "district_name VARCHAR(128) NULL, longitude DECIMAL(10,7) NULL, latitude DECIMAL(10,7) NULL, "
          + "highlights VARCHAR(512) NULL, listing_status VARCHAR(32) NOT NULL DEFAULT 'PUBLISHED', "
          + "cover_url VARCHAR(512) NULL, gallery_json TEXT NULL, "
          + "prelisted TINYINT NOT NULL DEFAULT 0, prelisting_no VARCHAR(64) NULL, "
          + "prelist_available_from DATE NULL, prelist_asking_rent DECIMAL(18,2) NULL, "
          + "prelist_incumbent_can_bid TINYINT NOT NULL DEFAULT 0, "
          + "data_version BIGINT NOT NULL DEFAULT 1, updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO resource_unit VALUES "
          + "(701, 10, 1, 2, 'ROOM-101', 'Suite 101 South', 'APARTMENT_UNIT', 62.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0),"
          + "(703, 10, 1, 2, 'ROOM-103', 'Suite 103 North', 'APARTMENT_UNIT', 88.00, 3, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0),"
          + "(704, 10, 1, 2, 'ROOM-BJ1', 'Guomao Loft', 'APARTMENT_UNIT', 70.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0),"
          + "(702, 20, 1, 2, 'ROOM-201', 'Other Tenant', 'APARTMENT_UNIT', 90.00, 8, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0)");
      st.execute("INSERT INTO resource_listing_profile (resource_unit_id, tenant_id, city_code, city_name, monthly_rent, orientation, distance_meters, nearby_landmark, district_name, highlights) VALUES "
          + "(701, 10, 'SHANGHAI', '上海', 4800.00, 'SOUTH', 350, '2号线静安寺站', '静安核心', '拎包入住,近地铁'),"
          + "(703, 10, 'SHANGHAI', '上海', 9500.00, 'NORTH', 1600, '7号线常熟路站', '徐汇中心', '大两居'),"
          + "(704, 10, 'BEIJING', '北京', 5500.00, 'SOUTH', 300, '10号线国贸站', '国贸CBD', '朝南景观'),"
          + "(702, 20, 'BEIJING', '北京', 4500.00, 'SOUTH', 200, '2号线', '静安', '他域')");
    }

    AppResourceV1Controller controller = new AppResourceV1Controller(ds);
    TenantContext t10 = new TenantContext(10L, 100L, 501L);

    ResponseEntity<ApiEnvelope<Object>> listResp = controller.listResources(
        t10, null, "上海市", null, null, null,
        new BigDecimal("3000"), new BigDecimal("6000"),
        "SOUTH,NORTH_SOUTH", 200, 500,
        null, null, null, "PRICE_ASC",
        "Suite", 1, 20, "trace-res-1");
    assertEquals(HttpStatus.OK, listResp.getStatusCode());
    assertEquals("0", listResp.getBody().code());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) listResp.getBody().data();
    assertEquals(1, items.size());
    assertEquals("ROOM-101", items.get(0).get("resourceCode"));
    assertEquals("SHANGHAI", items.get(0).get("cityCode"));
    assertEquals("上海", items.get(0).get("cityName"));
    assertEquals("SOUTH", items.get(0).get("orientation"));
    assertEquals(350, items.get(0).get("distanceMeters"));

    // Filter by Beijing city code
    ResponseEntity<ApiEnvelope<Object>> bjResp = controller.listResources(
        t10, null, "北京", null, null, null, null, null, null, null, null,
        null, null, null, "DEFAULT", null, 1, 20, "trace-res-bj");
    assertEquals(HttpStatus.OK, bjResp.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> bjItems = (List<Map<String, Object>>) bjResp.getBody().data();
    assertEquals(1, bjItems.size());
    assertEquals("ROOM-BJ1", bjItems.get(0).get("resourceCode"));

    // Cities aggregation scoped to tenant 10 (Shanghai=2, Beijing=1)
    ResponseEntity<ApiEnvelope<Object>> citiesResp = controller.listCities(t10, "trace-cities-1");
    assertEquals(HttpStatus.OK, citiesResp.getStatusCode());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> cities = (List<Map<String, Object>>) citiesResp.getBody().data();
    assertEquals(2, cities.size());
    assertEquals("SHANGHAI", cities.get(0).get("cityCode"));
    assertEquals(2, cities.get(0).get("listingCount"));
    assertEquals("BEIJING", cities.get(1).get("cityCode"));
    assertEquals(1, cities.get(1).get("listingCount"));

    ResponseEntity<ApiEnvelope<Object>> missResp = controller.getResource(t10, 702L, "trace-res-2");
    assertEquals(HttpStatus.NOT_FOUND, missResp.getStatusCode());
    assertEquals("RESOURCE_NOT_FOUND", missResp.getBody().code());
  }
}
