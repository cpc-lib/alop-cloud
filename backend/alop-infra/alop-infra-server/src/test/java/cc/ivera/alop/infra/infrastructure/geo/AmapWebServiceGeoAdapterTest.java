package cc.ivera.alop.infra.infrastructure.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoStatus;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class AmapWebServiceGeoAdapterTest {

  private final AmapWebServiceGeoAdapter adapter = new AmapWebServiceGeoAdapter("https://restapi.amap.com");

  @Test
  void parseGeocodeResponse_extractsCoordinatesAndAddressFields() throws Exception {
    String json = """
        {
          "status": "1",
          "info": "OK",
          "geocodes": [{
            "formatted_address": "上海市静安区南京西路1688号",
            "province": "上海市",
            "city": "上海市",
            "citycode": "021",
            "district": "静安区",
            "township": [],
            "adcode": "310106",
            "street": "南京西路",
            "number": "1688号",
            "location": "121.445012,31.224108",
            "level": "门牌号"
          }]
        }
        """;

    GeoResult result = adapter.parseGeocodeResponse(json, GeoMode.PLATFORM_MANAGED);
    assertEquals(GeoStatus.OK, result.status());
    assertEquals("AMAP", result.provider());
    assertEquals(GeoMode.PLATFORM_MANAGED, result.mode());
    assertEquals("上海市静安区南京西路1688号", result.formattedAddress());
    assertEquals("静安区", result.district());
    assertNull(result.township()); // empty [] array guarded cleanly
    assertEquals(new BigDecimal("121.445012"), result.longitude());
    assertEquals(new BigDecimal("31.224108"), result.latitude());
    assertEquals("310106", result.adcode());
  }

  @Test
  void parseRegeoResponse_fallsBackToProvinceWhenCityIsEmptyArray() throws Exception {
    String json = """
        {
          "status": "1",
          "info": "OK",
          "regeocode": {
            "formatted_address": "北京市朝阳区建国门外大街1号",
            "addressComponent": {
              "province": "北京市",
              "city": [],
              "citycode": "010",
              "district": "朝阳区",
              "township": "建外街道",
              "adcode": "110105",
              "streetNumber": {
                "street": "建国门外大街",
                "number": "1号"
              }
            }
          }
        }
        """;

    GeoResult result = adapter.parseRegeoResponse(json, GeoMode.TENANT_DIRECT, 39.9088, 116.4618);
    assertEquals(GeoStatus.OK, result.status());
    assertEquals(GeoMode.TENANT_DIRECT, result.mode());
    assertEquals("北京市", result.city());
    assertEquals("朝阳区", result.district());
    assertEquals("建外街道", result.township());
    assertEquals("建国门外大街", result.street());
    assertEquals("1号", result.streetNumber());
    assertEquals(BigDecimal.valueOf(116.4618), result.longitude());
    assertEquals(BigDecimal.valueOf(39.9088), result.latitude());
  }

  @Test
  void parseGeocodeResponse_handlesAmapErrorStatus() throws Exception {
    String json = """
        { "status": "0", "info": "INVALID_USER_KEY", "infocode": "10001" }
        """;
    GeoResult result = adapter.parseGeocodeResponse(json, GeoMode.PLATFORM_MANAGED);
    assertEquals(GeoStatus.PROVIDER_ERROR, result.status());
    assertEquals("AMap error: INVALID_USER_KEY", result.message());
  }

  @Test
  void parsePoiAroundResponse_extractsPoiListAndDistances() throws Exception {
    String json = """
        {
          "status": "1",
          "info": "OK",
          "pois": [
            {
              "name": "静安寺(地铁站)",
              "type": "交通设施服务;地铁站;地铁站",
              "address": "2号线;7号线;14号线",
              "distance": "285",
              "location": "121.446000,31.223800"
            }
          ]
        }
        """;
    var res = adapter.parsePoiAroundResponse(json, GeoMode.PLATFORM_MANAGED, "subway");
    assertEquals(GeoStatus.OK, res.status());
    assertEquals("subway", res.category());
    assertEquals(1, res.items().size());
    assertEquals("静安寺(地铁站)", res.items().get(0).name());
    assertEquals(285, res.items().get(0).distanceMeters());
    assertEquals(new BigDecimal("121.446000"), res.items().get(0).longitude());
  }
}
