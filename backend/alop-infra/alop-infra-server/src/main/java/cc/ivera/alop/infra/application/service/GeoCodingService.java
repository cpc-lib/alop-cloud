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
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Multi-tenant geocoding orchestration with:
 * - Global shared cache (cache hits do NOT consume tenant quota)
 * - Pluggable distributed cache store (Redis in multi-replica prod, in-memory default/fallback)
 * - Per-tenant monthly quota counter (soft degradation when exceeded)
 * - Default PLATFORM_MANAGED mode with extensible TENANT_DIRECT credential resolver
 */
public class GeoCodingService {

  private static final int MAX_CACHE_ENTRIES = 10_000;
  private static final Duration POI_CACHE_TTL = Duration.ofDays(30);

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

  private final ConcurrentHashMap<String, AtomicLong> usageCounters = new ConcurrentHashMap<>();

  public GeoCodingService(GeoCodingPort port, GeoCredentialResolver credentialResolver, Clock clock) {
    this(port, credentialResolver, clock, Duration.ofDays(7), new InMemoryGeoCacheStore(clock));
  }

  public GeoCodingService(
      GeoCodingPort port, GeoCredentialResolver credentialResolver, Clock clock, Duration cacheTtl) {
    this(port, credentialResolver, clock, cacheTtl, new InMemoryGeoCacheStore(clock));
  }

  public GeoCodingService(
      GeoCodingPort port,
      GeoCredentialResolver credentialResolver,
      Clock clock,
      Duration cacheTtl,
      GeoCacheStore cacheStore) {
    this.port = Objects.requireNonNull(port, "port must not be null");
    this.credentialResolver = Objects.requireNonNull(credentialResolver, "credentialResolver must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.cacheTtl = cacheTtl == null ? Duration.ofDays(7) : cacheTtl;
    this.cacheStore = cacheStore == null ? new InMemoryGeoCacheStore(clock) : cacheStore;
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
    if (cred.mode() == GeoMode.PLATFORM_MANAGED && !consumeQuota(tenantId, cred.monthlyQuota())) {
      return GeoResult.quotaExceeded(mode, currentUsage(tenantId), cred.monthlyQuota());
    }

    GeoResult result = port.geocode(cred.apiKey(), cred.mode(), normAddr, normCity);
    if (result.status() == GeoStatus.OK) {
      cacheStore.putGeo(cacheKey, result, cacheTtl);
    }
    return result;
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
    if (cred.mode() == GeoMode.PLATFORM_MANAGED && !consumeQuota(tenantId, cred.monthlyQuota())) {
      return GeoResult.quotaExceeded(mode, currentUsage(tenantId), cred.monthlyQuota());
    }

    GeoResult result = port.reverseGeocode(cred.apiKey(), cred.mode(), latitude, longitude, radiusMeters);
    if (result.status() == GeoStatus.OK) {
      cacheStore.putGeo(cacheKey, result, cacheTtl);
    }
    return result;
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
    if (cred.mode() == GeoMode.PLATFORM_MANAGED && !consumeQuota(tenantId, cred.monthlyQuota())) {
      return PoiAroundResult.quotaExceeded(mode, normCat, currentUsage(tenantId), cred.monthlyQuota());
    }

    PoiAroundResult result = port.searchAround(cred.apiKey(), cred.mode(), latitude, longitude, normCat, radiusMeters);
    if (result.status() == GeoStatus.OK) {
      cacheStore.putPoi(cacheKey, result, POI_CACHE_TTL);
    }
    return result;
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
    if (monthlyQuota <= 0) {
      return true;
    }
    AtomicLong counter = usageCounters.computeIfAbsent(quotaKey(tenantId), k -> new AtomicLong(0));
    long next = counter.incrementAndGet();
    if (next > monthlyQuota) {
      counter.decrementAndGet();
      return false;
    }
    return true;
  }

  private long currentUsage(long tenantId) {
    AtomicLong counter = usageCounters.get(quotaKey(tenantId));
    return counter == null ? 0L : counter.get();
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
        cache.remove(key);
        return Optional.empty();
      }
      return Optional.of(entry.result());
    }

    @Override
    public void putGeo(String key, GeoResult result, Duration ttl) {
      if (cache.size() >= MAX_CACHE_ENTRIES) {
        cache.clear();
      }
      cache.put(key, new CacheEntry(result, clock.instant().plus(ttl)));
    }

    @Override
    public Optional<PoiAroundResult> getPoi(String key) {
      PoiCacheEntry entry = poiCache.get(key);
      if (entry == null) {
        return Optional.empty();
      }
      if (clock.instant().isAfter(entry.expiresAt())) {
        poiCache.remove(key);
        return Optional.empty();
      }
      return Optional.of(entry.result());
    }

    @Override
    public void putPoi(String key, PoiAroundResult result, Duration ttl) {
      if (poiCache.size() >= MAX_CACHE_ENTRIES) {
        poiCache.clear();
      }
      poiCache.put(key, new PoiCacheEntry(result, clock.instant().plus(ttl)));
    }

    @Override
    public int size() {
      return cache.size() + poiCache.size();
    }
  }
}
