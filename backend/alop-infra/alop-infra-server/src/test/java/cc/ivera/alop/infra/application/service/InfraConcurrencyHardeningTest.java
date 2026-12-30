package cc.ivera.alop.infra.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Concurrency regression tests for P1-4 (GeoCodingService single-flight cold-key coalescing +
 * CAS quota enforcement) and P1-5 (Nacos Sentinel rule casMd5 optimistic conflict rejection).
 */
class InfraConcurrencyHardeningTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ZoneOffset.UTC);

  @Test
  void singleFlightCoalescesConcurrentColdGeocodeCallsToOneUpstreamCallAndOneQuotaUnit() throws Exception {
    AtomicInteger upstreamCalls = new AtomicInteger();
    GeoCodingModels.GeoCodingPort slowPort = new GeoCodingModels.GeoCodingPort() {
      @Override
      public GeoCodingModels.GeoResult geocode(
          String apiKey, GeoCodingModels.GeoMode mode, String address, String city) {
        upstreamCalls.incrementAndGet();
        try {
          Thread.sleep(50);
        } catch (InterruptedException ignored) {
        }
        return new GeoCodingModels.GeoResult(
            GeoCodingModels.GeoStatus.OK, "AMAP", mode, address,
            "上海市", "上海市", "021", "黄浦区", null, "310101", null, null,
            new BigDecimal("121.4737"), new BigDecimal("31.2304"), "门牌号", null);
      }

      @Override
      public GeoCodingModels.GeoResult reverseGeocode(
          String apiKey, GeoCodingModels.GeoMode mode, double lat, double lng, int radius) {
        return GeoCodingModels.GeoResult.notConfigured(mode);
      }
    };
    GeoCodingService svc = new GeoCodingService(
        slowPort,
        tid -> Optional.of(new GeoCodingModels.ResolvedCredential(GeoCodingModels.GeoMode.PLATFORM_MANAGED, "ak-test", 10)),
        FIXED_CLOCK);

    int threads = 12;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<GeoCodingModels.GeoResult>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(pool.submit(() -> {
        start.await();
        return svc.geocode(100L, "南京东路 100 号", "上海");
      }));
    }
    start.countDown();
    for (Future<GeoCodingModels.GeoResult> f : futures) {
      GeoCodingModels.GeoStatus st = f.get().status();
      assertTrue(st == GeoCodingModels.GeoStatus.OK || st == GeoCodingModels.GeoStatus.CACHE_HIT,
          "Expected OK or CACHE_HIT, got " + st);
    }
    pool.shutdown();

    assertEquals(1, upstreamCalls.get(), "Single-flight must coalesce concurrent misses into 1 upstream call");
    assertEquals(1L, svc.getUsage(100L).usedCount(), "Strictly 1 quota unit must be consumed");
  }

  @Test
  void nacosRuleUpdateSendsCasMd5AndReturns409OnConcurrentConflict() throws Exception {
    AtomicReference<String> receivedCasMd5 = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/nacos/v1/cs/configs", ex -> {
      if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        receivedCasMd5.set(ex.getRequestHeaders().getFirst("casMd5"));
        // Simulate Nacos CAS conflict rejection (HTTP 409 / false)
        byte[] bytes = "false".getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(409, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
          os.write(bytes);
        }
        return;
      }
      byte[] bytes = "[{\"resource\":\"alop-asset\",\"resourceMode\":0,\"grade\":1,\"count\":300,\"intervalSec\":1,\"burst\":60}]"
          .getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-MD5", "deadbeef0123456789abcdef01234567");
      ex.sendResponseHeaders(200, bytes.length);
      try (OutputStream os = ex.getResponseBody()) {
        os.write(bytes);
      }
    });
    server.start();
    try {
      String addr = "127.0.0.1:" + server.getAddress().getPort();
      ServiceGovernanceService svc = new ServiceGovernanceService(
          addr, "alop", "ALOP_GROUP", "ALOP_SENTINEL_GROUP", "http://" + addr, null, null, FIXED_CLOCK);

      BusinessException conflict = assertThrows(BusinessException.class, () ->
          svc.updateSentinelRuleThreshold(100L, 1L, "t-cas", "alop-gateway-gw-flow-rules",
              new ServiceGovernanceService.UpdateSentinelRuleCmd("alop-asset", 500, 1, 80, null, null)));
      assertEquals(409, conflict.error().httpStatus());
      assertEquals("deadbeef0123456789abcdef01234567", receivedCasMd5.get());
      assertTrue(conflict.error().code().contains("OPTIMISTIC_LOCK_CONFLICT"));
    } finally {
      server.stop(0);
    }
  }
}
