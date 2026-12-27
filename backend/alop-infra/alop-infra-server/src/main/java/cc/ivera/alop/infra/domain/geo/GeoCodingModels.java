package cc.ivera.alop.infra.domain.geo;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Pure domain models and ports for geocoding / reverse geocoding (AMap Web Service API v3 georegeo).
 * Zero Spring/HTTP/MyBatis dependencies.
 */
public final class GeoCodingModels {

  private GeoCodingModels() {}

  public enum GeoMode {
    PLATFORM_MANAGED,
    TENANT_DIRECT
  }

  public enum GeoStatus {
    OK,
    CACHE_HIT,
    NOT_CONFIGURED,
    QUOTA_EXCEEDED,
    PROVIDER_ERROR
  }

  public record GeoResult(
      GeoStatus status,
      String provider,
      GeoMode mode,
      String formattedAddress,
      String province,
      String city,
      String cityCode,
      String district,
      String township,
      String adcode,
      String street,
      String streetNumber,
      BigDecimal longitude,
      BigDecimal latitude,
      String level,
      String message) {

    public static GeoResult notConfigured(GeoMode mode) {
      return new GeoResult(
          GeoStatus.NOT_CONFIGURED, "AMAP", mode,
          null, null, null, null, null, null, null, null, null, null, null, null,
          "AMap Web Service API key is not configured (set ALOP_AMAP_WEB_SERVICE_KEY)");
    }

    public static GeoResult quotaExceeded(GeoMode mode, long used, int limit) {
      return new GeoResult(
          GeoStatus.QUOTA_EXCEEDED, "AMAP", mode,
          null, null, null, null, null, null, null, null, null, null, null, null,
          "Monthly geo quota exceeded (" + used + "/" + limit + ")");
    }

    public static GeoResult error(GeoMode mode, String message) {
      return new GeoResult(
          GeoStatus.PROVIDER_ERROR, "AMAP", mode,
          null, null, null, null, null, null, null, null, null, null, null, null,
          message);
    }

    public GeoResult asCacheHit(GeoMode effectiveMode) {
      return new GeoResult(
          GeoStatus.CACHE_HIT, provider, effectiveMode,
          formattedAddress, province, city, cityCode, district, township,
          adcode, street, streetNumber, longitude, latitude, level, message);
    }
  }

  public record PoiItem(
      String name,
      String type,
      String address,
      int distanceMeters,
      BigDecimal longitude,
      BigDecimal latitude) {}

  public record PoiAroundResult(
      GeoStatus status,
      String provider,
      GeoMode mode,
      String category,
      List<PoiItem> items,
      String message) {

    public static PoiAroundResult notConfigured(GeoMode mode, String category) {
      return new PoiAroundResult(
          GeoStatus.NOT_CONFIGURED, "AMAP", mode, category, List.of(),
          "AMap Web Service API key is not configured (set ALOP_AMAP_WEB_SERVICE_KEY)");
    }

    public static PoiAroundResult quotaExceeded(GeoMode mode, String category, long used, int limit) {
      return new PoiAroundResult(
          GeoStatus.QUOTA_EXCEEDED, "AMAP", mode, category, List.of(),
          "Monthly geo quota exceeded (" + used + "/" + limit + ")");
    }

    public static PoiAroundResult error(GeoMode mode, String category, String message) {
      return new PoiAroundResult(GeoStatus.PROVIDER_ERROR, "AMAP", mode, category, List.of(), message);
    }

    public PoiAroundResult asCacheHit(GeoMode effectiveMode) {
      return new PoiAroundResult(GeoStatus.CACHE_HIT, provider, effectiveMode, category, items, message);
    }
  }

  public record ResolvedCredential(GeoMode mode, String apiKey, int monthlyQuota) {}

  public interface GeoCredentialResolver {
    Optional<ResolvedCredential> resolve(long tenantId);
  }

  public interface GeoCacheStore {
    Optional<GeoResult> getGeo(String key);

    void putGeo(String key, GeoResult result, Duration ttl);

    Optional<PoiAroundResult> getPoi(String key);

    void putPoi(String key, PoiAroundResult result, Duration ttl);

    default int size() {
      return 0;
    }

    default String backend() {
      return "IN_MEMORY";
    }
  }

  public interface GeoCodingPort {
    GeoResult geocode(String apiKey, GeoMode mode, String address, String city);

    GeoResult reverseGeocode(String apiKey, GeoMode mode, double latitude, double longitude, int radiusMeters);

    default PoiAroundResult searchAround(
        String apiKey, GeoMode mode, double latitude, double longitude, String category, int radiusMeters) {
      return PoiAroundResult.error(mode, category, "POI around search not supported by adapter");
    }
  }
}
