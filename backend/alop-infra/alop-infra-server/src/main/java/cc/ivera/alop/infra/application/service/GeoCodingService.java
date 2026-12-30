package cc.ivera.alop.infra.application.service;

import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCacheStore;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCodingPort;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCredentialResolver;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoStatus;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.PoiAroundResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.ResolvedCredential;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Multi-tenant geocoding orchestration with:
 * - Global shared cache (cache hits do NOT consume tenant quota)
 * - Pluggable distributed cache store (Redis in multi-replica prod, in-memory default/fallback)
 * - Pluggable distributed monthly quota store (Redis atomic Lua in prod, lock-free CAS in-memory fallback)
 * - Single-flight cold-key miss coalescing so concurrent cache misses share one upstream call & quota unit
 * - Default PLATFORM_MANAGED mode with extensible TENANT_DIRECT credential resolver
 */
public class GeoCodingService {

  private static final int MAX_CACHE_ENTRIES = 10_000;
  private static final Duration POI_CACHE_TTL = Duration.ofDays(30);

  /** Pluggable atomic monthly quota store (Redis Lua in multi-replica prod; CAS in-memory default). */
  public interface GeoQuotaStore {
    boolean tryConsume(String quotaKey, int monthlyQuota);
    long currentUsage(String quotaKey);
  }

  public static final class InMemoryGeoQuotaStore implements GeoQuotaStore {
    private final ConcurrentHashMap<String, AtomicLong> usageCounters = new ConcurrentHashMap<>();

    @Override
    public boolean tryConsume(String quotaKey, int monthlyQuota) {
      if (monthlyQuota <= 0) {
        return true;
      }
      AtomicLong counter = usageCounters.computeIfAbsent(quotaKey, k -> new AtomicLong(0));
      while (true) {
        long cur = counter.get();
        if (cur >= monthlyQuota) {
          return false;
        }
        if (counter.compareAndSet(cur, cur + 1)) {
          return true;
        }
      }
    }

    @Override
    public long currentUsage(String quotaKey) {
      AtomicLong counter = usageCounters.get(quotaKey);
      return counter == null ? 0L : counter.get();
    }
  }

  public record GeoUsageView(
      long tenantId,
      String period,
      GeoMode mode,
      boolean configured,
      long usedCount,
      int monthlyQuota,
      int cacheSize) {}

  private final GeoCodingPort port;
  private final GeoCredentialResolver credentialResolver;
  private final Clock clock;
  private final Duration cacheTtl;
  private final GeoCacheStore cacheStore;
  private final GeoQuotaStore quotaStore;

  private final ConcurrentHashMap<String, CompletableFuture<GeoResult>> inFlightGeo = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, CompletableFuture<PoiAroundResult>> inFlightPoi = new ConcurrentHashMap<>();

  public GeoCodingService(GeoCodingPort port, GeoCredentialResolver credentialResolver, Clock clock) {
    this(port, credentialResolver, clock, Duration.ofDays(7),
        new InMemoryGeoCacheStore(clock), new InMemoryGeoQuotaStore());
  }

  public GeoCodingService(
      GeoCodingPort port, GeoCredentialResolver credentialResolver, Clock clock, Duration cacheTtl) {
    this(port, credentialResolver, clock, cacheTtl,
        new InMemoryGeoCacheStore(clock), new InMemoryGeoQuotaStore());
  }

  public GeoCodingService(
      GeoCodingPort port,
      GeoCredentialResolver credentialResolver,
      Clock clock,
      Duration cacheTtl,
      GeoCacheStore cacheStore) {
    this(port, credentialResolver, clock, cacheTtl, cacheStore, new InMemoryGeoQuotaStore());
  }

  public GeoCodingService(
      GeoCodingPort port,
      GeoCredentialResolver credentialResolver,
      Clock clock,
      Duration cacheTtl,
      GeoCacheStore cacheStore,
      GeoQuotaStore quotaStore) {
    this.port = Objects.requireNonNull(port, "port must not be null");
    this.credentialResolver = Objects.requireNonNull(credentialResolver, "credentialResolver must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.cacheTtl = cacheTtl == null ? Duration.ofDays(7) : cacheTtl;
    this.cacheStore = cacheStore == null ? new InMemoryGeoCacheStore(clock) : cacheStore;
    this.quotaStore = quotaStore == null ? new InMemoryGeoQuotaStore() : quotaStore;
  }

  public GeoResult geocode(long tenantId, String address, String city) {
    String normAddr = address == null ? "" : address.trim();
    String normCity = city == null ? "" : city.trim();
    if (normAddr.isEmpty()) {
      return GeoResult.error(GeoMode.PLATFORM_MANAGED, "address must not be blank");
    }
    Optional<ResolvedCredential> credOpt = credentialResolver.resolve(tenantId);
    GeoMode mode = credOpt.map(ResolvedCredential::mode).orElse(GeoMode.PLATFORM_MANAGED);

    String cacheKey = "geo:" + normCity.toLowerCase(Locale.ROOT) + ":" + normAddr.toLowerCase(Locale.ROOT);
    Optional<GeoResult> cached = cacheStore.getGeo(cacheKey);
    if (cached.isPresent()) {
      return cached.get().asCacheHit(mode);
    }

    if (credOpt.isEmpty() || credOpt.get().apiKey() == null || credOpt.get().apiKey().isBlank()) {
      return GeoResult.notConfigured(mode);
    }
    ResolvedCredential cred = credOpt.get();
    return executeSingleFlight(inFlightGeo, cacheKey, () -> {
      Optional<GeoResult> rechecked = cacheStore.getGeo(cacheKey);
      if (rechecked.isPresent()) {
        return rechecked.get().asCacheHit(mode);
      }
      if (cred.mode() == GeoMode.PLATFORM_MANAGED && !consumeQuota(tenantId, cred.monthlyQuota())) {
        return GeoResult.quotaExceeded(mode, currentUsage(tenantId), cred.monthlyQuota());
      }
      GeoResult result = port.geocode(cred.apiKey(), cred.mode(), normAddr, normCity);
      if (result.status() == GeoStatus.OK) {
        cacheStore.putGeo(cacheKey, result, cacheTtl);
      }
      return result;
    }, r -> r.status() == GeoStatus.OK ? r.asCacheHit(mode) : r);
  }

  public GeoResult reverseGeocode(long tenantId, double latitude, double longitude, int radiusMeters) {
    if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
      return GeoResult.error(GeoMode.PLATFORM_MANAGED, "Invalid latitude/longitude range");
    }
    Optional<ResolvedCredential> credOpt = credentialResolver.resolve(tenantId);
    GeoMode mode = credOpt.map(ResolvedCredential::mode).orElse(GeoMode.PLATFORM_MANAGED);

    // Round to 4 decimals (~10m precision) to maximize shared cache hit rate across tenants.
    String cacheKey = String.format(Locale.ROOT, "regeo:%.4f:%.4f:%d", latitude, longitude, radiusMeters);
    Optional<GeoResult> cached = cacheStore.getGeo(cacheKey);
    if (cached.isPresent()) {
      return cached.get().asCacheHit(mode);
    }

    if (credOpt.isEmpty() || credOpt.get().apiKey() == null || credOpt.get().apiKey().isBlank()) {
      return GeoResult.notConfigured(mode);
    }
    ResolvedCredential cred = credOpt.get();
    return executeSingleFlight(inFlightGeo, cacheKey, () -> {
      Optional<GeoResult> rechecked = cacheStore.getGeo(cacheKey);
      if (rechecked.isPresent()) {
        return rechecked.get().asCacheHit(mode);
      }
      if (cred.mode() == GeoMode.PLATFORM_MANAGED && !consumeQuota(tenantId, cred.monthlyQuota())) {
        return GeoResult.quotaExceeded(mode, currentUsage(tenantId), cred.monthlyQuota());
      }
      GeoResult result = port.reverseGeocode(cred.apiKey(), cred.mode(), latitude, longitude, radiusMeters);
      if (result.status() == GeoStatus.OK) {
        cacheStore.putGeo(cacheKey, result, cacheTtl);
      }
      return result;
    }, r -> r.status() == GeoStatus.OK ? r.asCacheHit(mode) : r);
  }

  public PoiAroundResult poiAround(
      long tenantId, double latitude, double longitude, String category, int radiusMeters) {
    String normCat = (category == null || category.isBlank()) ? "subway" : category.trim().toLowerCase(Locale.ROOT);
    if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
      return PoiAroundResult.error(GeoMode.PLATFORM_MANAGED, normCat, "Invalid latitude/longitude range");
    }
    Optional<ResolvedCredential> credOpt = credentialResolver.resolve(tenantId);
    GeoMode mode = credOpt.map(ResolvedCredential::mode).orElse(GeoMode.PLATFORM_MANAGED);

    String cacheKey = String.format(Locale.ROOT, "poi:%s:%.4f:%.4f:%d", normCat, latitude, longitude, radiusMeters);
    Optional<PoiAroundResult> cached = cacheStore.getPoi(cacheKey);
    if (cached.isPresent()) {
      return cached.get().asCacheHit(mode);
    }

    if (credOpt.isEmpty() || credOpt.get().apiKey() == null || credOpt.get().apiKey().isBlank()) {
      return PoiAroundResult.notConfigured(mode, normCat);
    }
    ResolvedCredential cred = credOpt.get();
    return executeSingleFlight(inFlightPoi, cacheKey, () -> {
      Optional<PoiAroundResult> rechecked = cacheStore.getPoi(cacheKey);
      if (rechecked.isPresent()) {
        return rechecked.get().asCacheHit(mode);
      }
      if (cred.mode() == GeoMode.PLATFORM_MANAGED && !consumeQuota(tenantId, cred.monthlyQuota())) {
        return PoiAroundResult.quotaExceeded(mode, normCat, currentUsage(tenantId), cred.monthlyQuota());
      }
      PoiAroundResult result = port.searchAround(cred.apiKey(), cred.mode(), latitude, longitude, normCat, radiusMeters);
      if (result.status() == GeoStatus.OK) {
        cacheStore.putPoi(cacheKey, result, POI_CACHE_TTL);
      }
      return result;
    }, r -> r.status() == GeoStatus.OK ? r.asCacheHit(mode) : r);
  }

  private static <T> T executeSingleFlight(
      ConcurrentHashMap<String, CompletableFuture<T>> map,
      String key,
      Supplier<T> loader,
      java.util.function.UnaryOperator<T> followerTransform) {
    CompletableFuture<T> mine = new CompletableFuture<>();
    CompletableFuture<T> existing = map.putIfAbsent(key, mine);
    if (existing != null) {
      try {
        T shared = existing.join();
        return followerTransform.apply(shared);
      } catch (CompletionException ce) {
        if (ce.getCause() instanceof RuntimeException re) {
          throw re;
        }
        throw ce;
      }
    }
    try {
      T result = loader.get();
      mine.complete(result);
      return result;
    } catch (Throwable t) {
      mine.completeExceptionally(t);
      throw t;
    } finally {
      map.remove(key, mine);
    }
  }

  public GeoUsageView getUsage(long tenantId) {
    Optional<ResolvedCredential> credOpt = credentialResolver.resolve(tenantId);
    GeoMode mode = credOpt.map(ResolvedCredential::mode).orElse(GeoMode.PLATFORM_MANAGED);
    boolean configured = credOpt.isPresent() && credOpt.get().apiKey() != null && !credOpt.get().apiKey().isBlank();
    int quota = credOpt.map(ResolvedCredential::monthlyQuota).orElse(0);
    return new GeoUsageView(
        tenantId, currentPeriod(), mode, configured, currentUsage(tenantId), quota, cacheStore.size());
  }

  public String cacheBackend() {
    return cacheStore.backend();
  }

  private boolean consumeQuota(long tenantId, int monthlyQuota) {
    return quotaStore.tryConsume(quotaKey(tenantId), monthlyQuota);
  }

  private long currentUsage(long tenantId) {
    return quotaStore.currentUsage(quotaKey(tenantId));
  }

  private String quotaKey(long tenantId) {
    return tenantId + ":" + currentPeriod();
  }

  private String currentPeriod() {
    return YearMonth.now(clock.withZone(ZoneOffset.UTC)).toString();
  }

  public static final class InMemoryGeoCacheStore implements GeoCacheStore {
    private record CacheEntry(GeoResult result, Instant expiresAt) {}
    private record PoiCacheEntry(PoiAroundResult result, Instant expiresAt) {}

    private final Clock clock;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PoiCacheEntry> poiCache = new ConcurrentHashMap<>();

    public InMemoryGeoCacheStore(Clock clock) {
      this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public Optional<GeoResult> getGeo(String key) {
      CacheEntry entry = cache.get(key);
      if (entry == null) {
        return Optional.empty();
      }
      if (clock.instant().isAfter(entry.expiresAt())) {
        // 2-arg remove prevents evicting a fresh entry written concurrently under the same key.
        cache.remove(key, entry);
        return Optional.empty();
      }
      return Optional.of(entry.result());
    }

    @Override
    public void putGeo(String key, GeoResult result, Duration ttl) {
      Instant now = clock.instant();
      if (cache.size() >= MAX_CACHE_ENTRIES) {
        evictExpiredOrBounded(cache, now, e -> now.isAfter(e.expiresAt()));
      }
      cache.put(key, new CacheEntry(result, now.plus(ttl)));
    }

    @Override
    public Optional<PoiAroundResult> getPoi(String key) {
      PoiCacheEntry entry = poiCache.get(key);
      if (entry == null) {
        return Optional.empty();
      }
      if (clock.instant().isAfter(entry.expiresAt())) {
        poiCache.remove(key, entry);
        return Optional.empty();
      }
      return Optional.of(entry.result());
    }

    @Override
    public void putPoi(String key, PoiAroundResult result, Duration ttl) {
      Instant now = clock.instant();
      if (poiCache.size() >= MAX_CACHE_ENTRIES) {
        evictExpiredOrBounded(poiCache, now, e -> now.isAfter(e.expiresAt()));
      }
      poiCache.put(key, new PoiCacheEntry(result, now.plus(ttl)));
    }

    private static <V> void evictExpiredOrBounded(
        ConcurrentHashMap<String, V> map, Instant now, java.util.function.Predicate<V> expired) {
      int removed = 0;
      for (Map.Entry<String, V> e : map.entrySet()) {
        if (expired.test(e.getValue()) && map.remove(e.getKey(), e.getValue())) {
          removed++;
        }
      }
      if (map.size() >= MAX_CACHE_ENTRIES && removed < 100) {
        int dropTarget = Math.max(100, MAX_CACHE_ENTRIES / 10);
        Iterator<Map.Entry<String, V>> it = map.entrySet().iterator();
        while (it.hasNext() && dropTarget > 0) {
          Map.Entry<String, V> e = it.next();
          if (map.remove(e.getKey(), e.getValue())) {
            dropTarget--;
          }
        }
      }
    }

    @Override
    public int size() {
      return cache.size() + poiCache.size();
    }
  }
}
