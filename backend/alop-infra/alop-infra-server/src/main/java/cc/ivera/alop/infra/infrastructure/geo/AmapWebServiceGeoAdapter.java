package cc.ivera.alop.infra.infrastructure.geo;

import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCodingPort;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoMode;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoStatus;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.PoiAroundResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.PoiItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * AMap Web Service API v3 adapter for geocoding and reverse geocoding.
 * Spec: https://lbs.amap.com/api/webservice/guide/api/georegeo
 * All coordinates strictly use GCJ-02. Never logs apiKey.
 */
public class AmapWebServiceGeoAdapter implements GeoCodingPort {

  public static final String DEFAULT_BASE_URL = "https://restapi.amap.com";

  private final String baseUrl;
  private final HttpClient httpClient;
  private final ObjectMapper objectMapper;
  private final Duration requestTimeout;

  public AmapWebServiceGeoAdapter(String baseUrl) {
    this(
        baseUrl,
        defaultPublicHttpsClient(),
        new ObjectMapper(),
        Duration.ofSeconds(5));
  }

  /**
   * Builds an HttpClient anchored to the JDK's default public cacerts truststore so external
   * HTTPS calls to restapi.amap.com remain strictly verified even when the JVM sets a custom
   * internal mTLS javax.net.ssl.trustStore.
   */
  private static HttpClient defaultPublicHttpsClient() {
    HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3));
    String javaHome = System.getProperty("java.home");
    if (javaHome != null && !javaHome.isBlank()) {
      Path cacerts = Path.of(javaHome, "lib", "security", "cacerts");
      if (Files.isReadable(cacerts)) {
        try (InputStream in = Files.newInputStream(cacerts)) {
          KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
          ks.load(in, "changeit".toCharArray());
          TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
          tmf.init(ks);
          SSLContext ctx = SSLContext.getInstance("TLS");
          ctx.init(null, tmf.getTrustManagers(), null);
          builder.sslContext(ctx);
        } catch (IOException | GeneralSecurityException ignored) {
          // Fall back to JVM default SSLContext.
        }
      }
    }
    return builder.build();
  }

  public AmapWebServiceGeoAdapter(
      String baseUrl, HttpClient httpClient, ObjectMapper objectMapper, Duration requestTimeout) {
    String normalized = (baseUrl == null || baseUrl.isBlank()) ? DEFAULT_BASE_URL : baseUrl.trim();
    this.baseUrl = normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.requestTimeout = requestTimeout == null ? Duration.ofSeconds(5) : requestTimeout;
  }

  @Override
  public GeoResult geocode(String apiKey, GeoMode mode, String address, String city) {
    if (apiKey == null || apiKey.isBlank()) {
      return GeoResult.notConfigured(mode);
    }
    if (address == null || address.isBlank()) {
      return GeoResult.error(mode, "address must not be blank");
    }
    StringBuilder url = new StringBuilder(baseUrl)
        .append("/v3/geocode/geo?output=JSON&key=").append(enc(apiKey.trim()))
        .append("&address=").append(enc(address.trim()));
    if (city != null && !city.isBlank()) {
      url.append("&city=").append(enc(city.trim()));
    }
    try {
      String body = get(url.toString());
      return parseGeocodeResponse(body, mode);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      return GeoResult.error(mode, "AMap geocode request failed: " + ex.getClass().getSimpleName());
    }
  }

  @Override
  public GeoResult reverseGeocode(String apiKey, GeoMode mode, double latitude, double longitude, int radiusMeters) {
    if (apiKey == null || apiKey.isBlank()) {
      return GeoResult.notConfigured(mode);
    }
    int safeRadius = Math.max(0, Math.min(3000, radiusMeters));
    // AMap spec requires "longitude,latitude" order (GCJ-02).
    String location = String.format(Locale.ROOT, "%.6f,%.6f", longitude, latitude);
    String url = baseUrl
        + "/v3/geocode/regeo?output=JSON&extensions=base&key=" + enc(apiKey.trim())
        + "&location=" + enc(location)
        + "&radius=" + safeRadius;
    try {
      String body = get(url);
      return parseRegeoResponse(body, mode, latitude, longitude);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      return GeoResult.error(mode, "AMap regeo request failed: " + ex.getClass().getSimpleName());
    }
  }

  @Override
  public PoiAroundResult searchAround(
      String apiKey, GeoMode mode, double latitude, double longitude, String category, int radiusMeters) {
    if (apiKey == null || apiKey.isBlank()) {
      return PoiAroundResult.notConfigured(mode, category);
    }
    String normCat = (category == null || category.isBlank()) ? "subway" : category.trim().toLowerCase(Locale.ROOT);
    String types = switch (normCat) {
      case "subway" -> "150500";
      case "bus" -> "150700";
      case "mall" -> "060100";
      case "hospital" -> "090100";
      case "school" -> "141200";
      default -> "150500";
    };
    int safeRadius = Math.max(100, Math.min(5000, radiusMeters));
    String location = String.format(Locale.ROOT, "%.6f,%.6f", longitude, latitude);
    String url = baseUrl
        + "/v3/place/around?output=JSON&offset=8&page=1&key=" + enc(apiKey.trim())
        + "&location=" + enc(location)
        + "&types=" + enc(types)
        + "&radius=" + safeRadius;
    try {
      String body = get(url);
      return parsePoiAroundResponse(body, mode, normCat);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      return PoiAroundResult.error(mode, normCat, "AMap place/around request failed: " + ex.getClass().getSimpleName());
    }
  }

  PoiAroundResult parsePoiAroundResponse(String body, GeoMode mode, String category) throws IOException {
    JsonNode root = objectMapper.readTree(body);
    if (!"1".equals(text(root, "status"))) {
      return PoiAroundResult.error(mode, category, "AMap error: " + fallback(text(root, "info"), "UNKNOWN"));
    }
    JsonNode pois = root.path("pois");
    List<PoiItem> items = new ArrayList<>();
    if (pois.isArray()) {
      for (JsonNode p : pois) {
        String loc = text(p, "location");
        BigDecimal lon = null;
        BigDecimal lat = null;
        if (loc != null && loc.contains(",")) {
          String[] parts = loc.split(",");
          if (parts.length == 2) {
            lon = parseDecimal(parts[0]);
            lat = parseDecimal(parts[1]);
          }
        }
        String distRaw = text(p, "distance");
        int dist = 0;
        if (distRaw != null) {
          try {
            dist = (int) Math.round(Double.parseDouble(distRaw));
          } catch (NumberFormatException ignored) {
            dist = 0;
          }
        }
        items.add(new PoiItem(
            text(p, "name"),
            text(p, "type"),
            text(p, "address"),
            dist,
            lon,
            lat));
      }
    }
    return new PoiAroundResult(GeoStatus.OK, "AMAP", mode, category, List.copyOf(items), null);
  }

  private String get(String url) throws IOException, InterruptedException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(requestTimeout)
        .GET()
        .build();
    HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
      throw new IOException("HTTP " + resp.statusCode());
    }
    return resp.body();
  }

  GeoResult parseGeocodeResponse(String body, GeoMode mode) throws IOException {
    JsonNode root = objectMapper.readTree(body);
    if (!"1".equals(text(root, "status"))) {
      return GeoResult.error(mode, "AMap error: " + fallback(text(root, "info"), "UNKNOWN"));
    }
    JsonNode geocodes = root.path("geocodes");
    if (!geocodes.isArray() || geocodes.isEmpty()) {
      return GeoResult.error(mode, "No geocoding result found");
    }
    JsonNode g = geocodes.get(0);
    String loc = text(g, "location");
    BigDecimal lon = null;
    BigDecimal lat = null;
    if (loc != null && loc.contains(",")) {
      String[] parts = loc.split(",");
      if (parts.length == 2) {
        lon = parseDecimal(parts[0]);
        lat = parseDecimal(parts[1]);
      }
    }
    return new GeoResult(
        GeoStatus.OK,
        "AMAP",
        mode,
        text(g, "formatted_address"),
        text(g, "province"),
        text(g, "city"),
        text(g, "citycode"),
        text(g, "district"),
        text(g, "township"),
        text(g, "adcode"),
        text(g, "street"),
        text(g, "number"),
        lon,
        lat,
        text(g, "level"),
        null);
  }

  GeoResult parseRegeoResponse(String body, GeoMode mode, double latitude, double longitude) throws IOException {
    JsonNode root = objectMapper.readTree(body);
    if (!"1".equals(text(root, "status"))) {
      return GeoResult.error(mode, "AMap error: " + fallback(text(root, "info"), "UNKNOWN"));
    }
    JsonNode regeo = root.path("regeocode");
    JsonNode ac = regeo.path("addressComponent");
    JsonNode sn = ac.path("streetNumber");
    String city = text(ac, "city");
    if (city == null || city.isBlank()) {
      // Direct-controlled municipalities (Beijing/Shanghai/Tianjin/Chongqing) return [] for city.
      city = text(ac, "province");
    }
    return new GeoResult(
        GeoStatus.OK,
        "AMAP",
        mode,
        text(regeo, "formatted_address"),
        text(ac, "province"),
        city,
        text(ac, "citycode"),
        text(ac, "district"),
        text(ac, "township"),
        text(ac, "adcode"),
        text(sn, "street"),
        text(sn, "number"),
        BigDecimal.valueOf(longitude),
        BigDecimal.valueOf(latitude),
        null,
        null);
  }

  /** AMap returns empty JSON arrays ([]) for missing string fields; guard strictly. */
  private static String text(JsonNode parent, String field) {
    JsonNode node = parent.path(field);
    if (node.isMissingNode() || node.isNull() || node.isArray() || node.isObject()) {
      return null;
    }
    String val = node.asText();
    return val == null || val.isBlank() ? null : val.trim();
  }

  private static String fallback(String value, String def) {
    return (value == null || value.isBlank()) ? def : value;
  }

  private static BigDecimal parseDecimal(String raw) {
    try {
      return new BigDecimal(raw.trim());
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static String enc(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
