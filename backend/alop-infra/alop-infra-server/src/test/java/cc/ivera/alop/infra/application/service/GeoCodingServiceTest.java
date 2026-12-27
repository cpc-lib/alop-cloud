package cc.ivera.alop.infra.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCodingPort;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoStatus;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.ResolvedCredential;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class GeoCodingServiceTest {

  private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

  private static GeoResult okResult(String addr, double lat, double lon) {
    return new GeoResult(
        GeoStatus.OK, "AMAP", GeoMode.PLATFORM_MANAGED,
        addr, "上海市", "上海市", "021", "静安区", "静安寺街道", "310106",
        "南京西路", "1688号", BigDecimal.valueOf(lon), BigDecimal.valueOf(lat), "门牌号", null);
  }

  @Test
  void geocode_cachesGloballyAndDoesNotDoubleChargeQuota() {
    AtomicInteger calls = new AtomicInteger();
    GeoCodingPort stubPort = new GeoCodingPort() {
      @Override
      public GeoResult geocode(String apiKey, GeoMode mode, String address, String city) {
        calls.incrementAndGet();
        return okResult(address, 31.224, 121.445);
      }

      @Override
      public GeoResult reverseGeocode(String apiKey, GeoMode mode, double lat, double lon, int radius) {
        calls.incrementAndGet();
        return okResult("上海市静安寺", lat, lon);
      }
    };

    GeoCodingService service = new GeoCodingService(
        stubPort,
        tid -> Optional.of(new ResolvedCredential(GeoMode.PLATFORM_MANAGED, "test-key", 1)),
        FIXED_CLOCK);

    GeoResult first = service.geocode(100L, "静安寺", "上海");
    assertEquals(GeoStatus.OK, first.status());
    assertEquals(1, calls.get());

    // Tenant 200 hits shared global cache — zero extra AMap call, zero quota consumed!
    GeoResult second = service.geocode(200L, "静安寺", "上海");
    assertEquals(GeoStatus.CACHE_HIT, second.status());
    assertEquals(1, calls.get());
    assertEquals(1L, service.getUsage(100L).usedCount());
    assertEquals(0L, service.getUsage(200L).usedCount());

    // Tenant 100 exceeding quota=1 on a new uncached address degrades cleanly.
    GeoResult overQuota = service.geocode(100L, "徐家汇", "上海");
    assertEquals(GeoStatus.QUOTA_EXCEEDED, overQuota.status());
    assertEquals(1, calls.get());
  }

  @Test
  void reverseGeocode_returnsNotConfiguredWhenKeyMissing() {
    GeoCodingPort failIfCalled = new GeoCodingPort() {
      @Override
      public GeoResult geocode(String apiKey, GeoMode mode, String address, String city) {
        throw new AssertionError("Should not invoke provider");
      }

      @Override
      public GeoResult reverseGeocode(String apiKey, GeoMode mode, double lat, double lon, int radius) {
        throw new AssertionError("Should not invoke provider");
      }
    };

    GeoCodingService service = new GeoCodingService(failIfCalled, tid -> Optional.empty(), FIXED_CLOCK);
    GeoResult res = service.reverseGeocode(100L, 31.224, 121.445, 1000);
    assertEquals(GeoStatus.NOT_CONFIGURED, res.status());
    assertFalse(service.getUsage(100L).configured());
  }

  @Test
  void reverseGeocode_roundsCoordsTo4DecimalsForSharedCache() {
    AtomicInteger calls = new AtomicInteger();
    GeoCodingPort stub = new GeoCodingPort() {
      @Override
      public GeoResult geocode(String apiKey, GeoMode mode, String address, String city) {
        return okResult(address, 31.224, 121.445);
      }

      @Override
      public GeoResult reverseGeocode(String apiKey, GeoMode mode, double lat, double lon, int radius) {
        calls.incrementAndGet();
        return okResult("静安寺附近", lat, lon);
      }
    };

    GeoCodingService service = new GeoCodingService(
        stub,
        tid -> Optional.of(new ResolvedCredential(GeoMode.PLATFORM_MANAGED, "k", 10)),
        FIXED_CLOCK);

    assertEquals(GeoStatus.OK, service.reverseGeocode(100L, 31.22401, 121.44501, 1000).status());
    assertEquals(GeoStatus.CACHE_HIT, service.reverseGeocode(100L, 31.22404, 121.44504, 1000).status());
    assertEquals(1, calls.get());
    assertTrue(service.getUsage(100L).configured());
  }
}
