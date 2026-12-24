package com.company.alop.search.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.search.domain.listingindex.ListingSearchDocument;
import com.company.alop.search.infrastructure.integration.ElasticsearchListingIndexGateway;
import com.company.alop.search.infrastructure.integration.InMemoryListingSearchGateway;
import com.company.alop.search.infrastructure.integration.SearchListingGateway.ListingSearchQuery;
import com.company.alop.search.infrastructure.mq.SearchProjectionMessageParser;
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
                 "nearbyLandmark":"2号线静安寺站","longitude":121.445,"latitude":31.224}}
        """;
    var pub = SearchProjectionMessageParser.parseListingEvent(pubJson, SearchProjectionMessageParser.LISTING_PUBLISHED_EVENT);
    assertEquals("PUBLISHED", pub.listingDocument().status());
    assertEquals("SHANGHAI", pub.listingDocument().cityCode());
    assertEquals(2L, pub.aggregateVersion());

    String offJson = pubJson
        .replace("asset.listing.published.v1", "asset.listing.offline.v1")
        .replace("\"aggregateVersion\":2", "\"aggregateVersion\":3");
    var off = SearchProjectionMessageParser.parseListingEvent(offJson, SearchProjectionMessageParser.LISTING_OFFLINE_EVENT);
    assertEquals("OFFLINE", off.listingDocument().status());
    assertEquals(3L, off.aggregateVersion());
  }
}
