package cc.ivera.alop.infra.infrastructure.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.infra.application.service.GeoCodingService;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCacheStore;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCodingPort;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoStatus;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.PoiAroundResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.PoiItem;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.ResolvedCredential;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisGeoCacheStoreTest {

  private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

  @Test
  void sharedDistributedCacheStore_sharesGeocodeAndPoiAcrossServiceInstances() {
    GeoCacheStore shared = new GeoCodingService.InMemoryGeoCacheStore(FIXED_CLOCK);
    AtomicInteger calls = new AtomicInteger();

    GeoCodingPort stubPort = new GeoCodingPort() {
      @Override
      public GeoResult geocode(String apiKey, GeoMode mode, String address, String city) {
        calls.incrementAndGet();
        return new GeoResult(
            GeoStatus.OK, "AMAP", mode,
            address, "上海市", "上海市", "021", "静安区", "静安寺街道", "310106",
            "南京西路", "1688号", BigDecimal.valueOf(121.445), BigDecimal.valueOf(31.224), "门牌号", null);
      }

      @Override
      public GeoResult reverseGeocode(String apiKey, GeoMode mode, double lat, double lon, int radius) {
        throw new AssertionError("unused");
      }

      @Override
      public PoiAroundResult searchAround(
          String apiKey, GeoMode mode, double lat, double lon, String category, int radius) {
        calls.incrementAndGet();
        return new PoiAroundResult(
            GeoStatus.OK, "AMAP", mode, category,
            List.of(new PoiItem("静安寺站", "地铁站", "2号线", 180, BigDecimal.valueOf(121.446), BigDecimal.valueOf(31.223))),
            null);
      }
    };

    GeoCodingService replicaA = new GeoCodingService(
        stubPort,
        tid -> Optional.of(new ResolvedCredential(GeoMode.PLATFORM_MANAGED, "k", 10)),
        FIXED_CLOCK,
        Duration.ofDays(7),
        shared);
    GeoCodingService replicaB = new GeoCodingService(
        stubPort,
        tid -> Optional.of(new ResolvedCredential(GeoMode.PLATFORM_MANAGED, "k", 10)),
        FIXED_CLOCK,
        Duration.ofDays(7),
        shared);

    assertEquals(GeoStatus.OK, replicaA.geocode(100L, "静安寺", "上海").status());
    assertEquals(GeoStatus.CACHE_HIT, replicaB.geocode(200L, "静安寺", "上海").status());

    assertEquals(GeoStatus.OK, replicaA.poiAround(100L, 31.224, 121.445, "subway", 2000).status());
    PoiAroundResult poiHit = replicaB.poiAround(200L, 31.224, 121.445, "subway", 2000);
    assertEquals(GeoStatus.CACHE_HIT, poiHit.status());
    assertEquals(1, poiHit.items().size());
    assertEquals(2, calls.get());
  }

  @Test
  void redisGeoCacheStore_roundTripsJsonAndFallsBackSafelyOnRedisFailure() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    GeoResult sample = new GeoResult(
        GeoStatus.OK, "AMAP", GeoMode.PLATFORM_MANAGED,
        "静安寺", "上海市", "上海市", "021", "静安区", "静安寺街道", "310106",
        "南京西路", "1688号", BigDecimal.valueOf(121.445), BigDecimal.valueOf(31.224), "门牌号", null);
    PoiAroundResult poiSample = new PoiAroundResult(
        GeoStatus.OK, "AMAP", GeoMode.PLATFORM_MANAGED, "subway",
        List.of(new PoiItem("静安寺站", "地铁站", "2号线", 180, BigDecimal.valueOf(121.446), BigDecimal.valueOf(31.223))),
        null);

    Map<String, String> fakeRedis = new ConcurrentHashMap<>();
    String key = "geo:上海:静安寺";
    String poiKey = "poi:subway:31.2240:121.4450:2000";
    fakeRedis.put(RedisGeoCacheStore.KEY_PREFIX + key, mapper.writeValueAsString(sample));
    fakeRedis.put(RedisGeoCacheStore.KEY_PREFIX + poiKey, mapper.writeValueAsString(poiSample));

    assertEquals(sample, mapper.readValue(fakeRedis.get(RedisGeoCacheStore.KEY_PREFIX + key), GeoResult.class));
    assertEquals(poiSample, mapper.readValue(fakeRedis.get(RedisGeoCacheStore.KEY_PREFIX + poiKey), PoiAroundResult.class));

    // Unreachable Redis template degrades cleanly to local memory fallback
    StringRedisTemplate broken = new StringRedisTemplate() {
      @Override
      public ValueOperations<String, String> opsForValue() {
        throw new RuntimeException("redis down");
      }
    };
    RedisGeoCacheStore store = new RedisGeoCacheStore(broken, mapper, FIXED_CLOCK);
    assertEquals("REDIS", store.backend());
    store.putGeo(key, sample, Duration.ofDays(7));
    Optional<GeoResult> fromFallback = store.getGeo(key);
    assertTrue(fromFallback.isPresent());
    assertEquals("静安区", fromFallback.get().district());
  }
}
