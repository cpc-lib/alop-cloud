package cc.ivera.alop.search.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.search.domain.listingindex.ListingSearchDocument;
import cc.ivera.alop.search.infrastructure.integration.ElasticsearchListingIndexGateway;
import cc.ivera.alop.search.infrastructure.integration.InMemoryListingSearchGateway;
import cc.ivera.alop.search.infrastructure.integration.SearchListingGateway.ListingSearchQuery;
import cc.ivera.alop.search.infrastructure.mq.SearchProjectionMessageParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ListingSearchExternalVersionAndOfflineTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void preventsOutOfOrderPublishFromResurrectingLogicallyOfflinedListing() {
    InMemoryListingSearchGateway gw = new InMemoryListingSearchGateway();

    // v1 published (Jing'an ~0m) and v1 published (Huaihai ~1.5km)
    ListingSearchDocument jingan = new ListingSearchDocument(
        100L, 1001L, "APT-01", 1L, "静安阳光一居", "PUBLISHED", "evt-1", 1L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "静安核心",
        new BigDecimal("5200"), new BigDecimal("58.5"), "SOUTH", 300,
        "2号线静安寺站", new BigDecimal("121.4450"), new BigDecimal("31.2240"), "精装,近地铁");
    ListingSearchDocument huaihai = new ListingSearchDocument(
        100L, 1002L, "APT-02", 1L, "淮海路东南轻奢一居", "PUBLISHED", "evt-2", 1L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "淮海中路",
        new BigDecimal("6400"), new BigDecimal("66.0"), "SOUTHEAST", 380,
        "10号线陕西南路站", new BigDecimal("121.4580"), new BigDecimal("31.2160"), "设计师精装");
    assertTrue(gw.upsertVersioned(jingan));
    assertTrue(gw.upsertVersioned(huaihai));

    // Geo-distance ring [1000m, 2000m] from Jing'an matches ONLY huaihai (~1.5km)
    var ringHits = gw.searchPublished(new ListingSearchQuery(
        100L, "SHANGHAI", null, null, null, List.of(),
        1000, 2000, 31.2240, 121.4450, null, "DISTANCE_ASC", 1, 20));
    assertEquals(1, ringHits.size());
    assertEquals(1002L, ringHits.get(0).document().listingId());
    assertEquals(2L, gw.aggregateCities(100L).get(0).listingCount());

    // v2 logical OFFLINE tombstone hides listing 1002 from search and city agg
    ListingSearchDocument offlineV2 = new ListingSearchDocument(
        100L, 1002L, "APT-02", 1L, "淮海路东南轻奢一居", "OFFLINE", "evt-3", 2L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "淮海中路",
        new BigDecimal("6400"), new BigDecimal("66.0"), "SOUTHEAST", 380,
        "10号线陕西南路站", new BigDecimal("121.4580"), new BigDecimal("31.2160"), "设计师精装");
    assertTrue(gw.upsertVersioned(offlineV2));
    assertTrue(gw.searchPublished(new ListingSearchQuery(
        100L, "SHANGHAI", null, null, null, List.of(),
        1000, 2000, 31.2240, 121.4450, null, "DISTANCE_ASC", 1, 20)).isEmpty());
    assertEquals(1L, gw.aggregateCities(100L).get(0).listingCount());
    assertEquals("OFFLINE", gw.findRaw(100L, 1002L).orElseThrow().status());

    // Delayed out-of-order PUBLISHED v1 MUST be rejected and NOT resurrect OFFLINE v2
    assertFalse(gw.upsertVersioned(huaihai));
    assertEquals("OFFLINE", gw.findRaw(100L, 1002L).orElseThrow().status());
    assertEquals(2L, gw.findRaw(100L, 1002L).orElseThrow().sourceVersion());

    // Legitimate re-publish at v3 succeeds
    ListingSearchDocument republishV3 = new ListingSearchDocument(
        100L, 1002L, "APT-02", 1L, "淮海路东南轻奢一居", "PUBLISHED", "evt-4", 3L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "淮海中路",
        new BigDecimal("6600"), new BigDecimal("66.0"), "SOUTHEAST", 380,
        "10号线陕西南路站", new BigDecimal("121.4580"), new BigDecimal("31.2160"), "设计师精装");
    assertTrue(gw.upsertVersioned(republishV3));
    assertEquals(2L, gw.aggregateCities(100L).get(0).listingCount());
  }

  @Test
  void elasticsearchGatewayUsesExternalGteWaitForRefreshOnOfflineAndHandles409() throws Exception {
    AtomicReference<String> lastUri = new AtomicReference<>("");
    AtomicReference<String> lastBody = new AtomicReference<>("");
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> {
      lastUri.set(ex.getRequestURI().toString());
      lastBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      int status = lastUri.get().contains("version=1") ? 409 : 200;
      byte[] resp = "{\"result\":\"updated\"}".getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(status, resp.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(resp);
      }
    });
    server.start();
    try {
      String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
      ElasticsearchListingIndexGateway gw = new ElasticsearchListingIndexGateway(baseUrl, "alop_listing_read", null);

      ListingSearchDocument offlineDoc = new ListingSearchDocument(
          100L, 501L, "APT-501", 1L, "下架房源", "OFFLINE", "evt-off", 5L,
          "APARTMENT_UNIT", "SHANGHAI", "上海", "静安",
          new BigDecimal("5200"), new BigDecimal("58"), "SOUTH", 300,
          "静安寺站", new BigDecimal("121.4450"), new BigDecimal("31.2240"), "精装");
      assertTrue(gw.upsertVersioned(offlineDoc));
      assertTrue(lastUri.get().contains("version=5"));
      assertTrue(lastUri.get().contains("version_type=external_gte"));
      assertTrue(lastUri.get().contains("refresh=wait_for"));
      JsonNode docJson = MAPPER.readTree(lastBody.get());
      assertEquals("OFFLINE", docJson.path("status").asText());
      assertEquals(31.224, docJson.path("location").path("lat").asDouble(), 0.0001);

      // Simulate ES HTTP 409 version conflict on stale v1 event
      ListingSearchDocument staleDoc = new ListingSearchDocument(
          100L, 501L, "APT-501", 1L, "旧上架房源", "PUBLISHED", "evt-old", 1L);
      assertFalse(gw.upsertVersioned(staleDoc));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void parsesListingPublishedAndOfflineEventEnvelopes() {
    String pubJson = """
        {"eventId":"evt-pub-1","eventType":"asset.listing.published.v1","tenantId":"100","aggregateVersion":2,
         "data":{"resourceUnitId":501,"assetId":1,"resourceCode":"APT-501","resourceName":"静安南向一居",
                 "resourceType":"APARTMENT_UNIT","cityCode":"SHANGHAI","cityName":"上海",
                 "monthlyRent":5600,"area":58.5,"orientation":"SOUTH","distanceMeters":300,
                 "nearbyLandmark":"2号线静安寺站","longitude":121.445,"latitude":31.224,
                 "coverUrl":"http://rustfs/alop-listings-public/9001/cover.jpg"}}
        """;
    var pub = SearchProjectionMessageParser.parseListingEvent(pubJson, SearchProjectionMessageParser.LISTING_PUBLISHED_EVENT);
    assertEquals("PUBLISHED", pub.listingDocument().status());
    assertEquals("SHANGHAI", pub.listingDocument().cityCode());
    assertEquals("http://rustfs/alop-listings-public/9001/cover.jpg", pub.listingDocument().coverUrl());
    assertEquals(2L, pub.aggregateVersion());

    String offJson = pubJson
        .replace("asset.listing.published.v1", "asset.listing.offline.v1")
        .replace("\"aggregateVersion\":2", "\"aggregateVersion\":3");
    var off = SearchProjectionMessageParser.parseListingEvent(offJson, SearchProjectionMessageParser.LISTING_OFFLINE_EVENT);
    assertEquals("OFFLINE", off.listingDocument().status());
    assertEquals("http://rustfs/alop-listings-public/9001/cover.jpg", off.listingDocument().coverUrl());
    assertEquals(3L, off.aggregateVersion());
  }

  @Test
  void aggregatesDashboardKpiAndCrossFilteredDistributions() {
    InMemoryListingSearchGateway gw = new InMemoryListingSearchGateway();
    gw.upsertVersioned(new ListingSearchDocument(
        100L, 1L, "SH-1", 1L, "静安一居", "PUBLISHED", "e1", 1L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "静安",
        new BigDecimal("5000"), new BigDecimal("50"), "SOUTH", 300, "静安寺", null, null, null));
    gw.upsertVersioned(new ListingSearchDocument(
        100L, 2L, "SH-2", 1L, "徐汇办公", "PUBLISHED", "e2", 1L,
        "OFFICE_UNIT", "SHANGHAI", "上海", "徐汇",
        new BigDecimal("18000"), new BigDecimal("150"), "SOUTHEAST", 1500, "徐家汇", null, null, null));
    gw.upsertVersioned(new ListingSearchDocument(
        100L, 3L, "BJ-1", 2L, "国贸一居", "PUBLISHED", "e3", 1L,
        "APARTMENT_UNIT", "BEIJING", "北京", "国贸",
        new BigDecimal("6500"), new BigDecimal("65"), "SOUTH", 450, "国贸", null, null, null));
    gw.upsertVersioned(new ListingSearchDocument(
        100L, 4L, "SH-OFF", 1L, "已下架", "OFFLINE", "e4", 2L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "静安",
        new BigDecimal("4000"), new BigDecimal("40"), "NORTH", 800, "静安寺", null, null, null));
    // Other tenant doc must never leak
    gw.upsertVersioned(new ListingSearchDocument(
        200L, 9L, "OT-1", 9L, "他域", "PUBLISHED", "e9", 1L,
        "APARTMENT_UNIT", "SHANGHAI", "上海", "静安",
        new BigDecimal("9999"), new BigDecimal("99"), "SOUTH", 100, "静安寺", null, null, null));

    var all = gw.aggregateDashboard(100L, null, null);
    assertEquals(3L, all.kpi().publishedCount());
    assertEquals(1L, all.kpi().offlineCount());
    assertEquals(265.0, all.kpi().totalArea(), 0.01);
    assertEquals(2, all.kpi().cityCount());
    assertEquals(2L, all.cities().get(0).listingCount());
    assertEquals(1L, all.priceBuckets().get(3).count()); // ¥15k以上
    assertEquals(2L, all.distanceBands().get(0).count()); // 500m内
    assertEquals(1L, all.distanceBands().get(2).count()); // 1km-2km

    // Cross-filter by cityCode=SHANGHAI
    var sh = gw.aggregateDashboard(100L, "SHANGHAI", null);
    assertEquals(2L, sh.kpi().publishedCount());
    assertEquals(1L, sh.kpi().offlineCount());
    assertEquals(200.0, sh.kpi().totalArea(), 0.01);
  }
}
