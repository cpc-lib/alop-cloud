package com.company.alop.search.infrastructure.integration;

import com.company.alop.search.domain.listingindex.ListingSearchDocument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Lightweight Elasticsearch REST adapter implementing:
 * <ul>
 *   <li>{@code PUT /{index}/_doc/{id}?version={v}&version_type=external_gte} for out-of-order safety.</li>
 *   <li>{@code refresh=wait_for} on logical {@code OFFLINE} tombstones for near-instant delisting.</li>
 *   <li>{@code geo_distance} ring filter ({@code [minDistanceMeters, maxDistanceMeters]}) &amp; city terms agg.</li>
 *   <li>Atomic {@code POST /_aliases} swap for zero-downtime reindexing.</li>
 * </ul>
 */
public class ElasticsearchListingIndexGateway implements SearchListingGateway {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final String baseUrl;
  private final String indexAlias;
  private final String apiKeyHeader;
  private final HttpClient httpClient;

  public ElasticsearchListingIndexGateway(String baseUrl, String indexAlias, String apiKey) {
    this(baseUrl, indexAlias, apiKey, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
  }

  public ElasticsearchListingIndexGateway(
      String baseUrl, String indexAlias, String apiKey, HttpClient httpClient) {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("Elasticsearch baseUrl must not be blank");
    }
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    this.indexAlias = (indexAlias == null || indexAlias.isBlank()) ? "alop_listing_read" : indexAlias.trim();
    this.apiKeyHeader = (apiKey == null || apiKey.isBlank()) ? null : "ApiKey " + apiKey.trim();
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
  }

  @Override
  public boolean upsertVersioned(ListingSearchDocument doc) {
    Objects.requireNonNull(doc, "doc must not be null");
    String encodedId = URLEncoder.encode(doc.documentId(), StandardCharsets.UTF_8);
    String refresh = doc.isOffline() ? "&refresh=wait_for" : "";
    String url = baseUrl + "/" + indexAlias + "/_doc/" + encodedId
        + "?version=" + doc.sourceVersion() + "&version_type=external_gte" + refresh;
    try {
      String body = MAPPER.writeValueAsString(toEsDocument(doc));
      HttpResponse<String> resp = send("PUT", url, body);
      if (resp.statusCode() == 409) {
        // Stale event rejected by Elasticsearch external_gte versioning
        return false;
      }
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new IllegalStateException("ES upsert failed with HTTP " + resp.statusCode() + ": " + resp.body());
      }
      return true;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new IllegalStateException("Failed to upsert listing into Elasticsearch", ex);
    }
  }

  @Override
  public List<ListingSearchHit> searchPublished(ListingSearchQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    String url = baseUrl + "/" + indexAlias + "/_search";
    try {
      String body = MAPPER.writeValueAsString(buildSearchRequestBody(query));
      HttpResponse<String> resp = send("POST", url, body);
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new IllegalStateException("ES search failed with HTTP " + resp.statusCode() + ": " + resp.body());
      }
      return parseSearchHits(resp.body(), query.userLat() != null && query.userLng() != null);
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new IllegalStateException("Failed to query Elasticsearch listings", ex);
    }
  }

  @Override
  public List<CityCount> aggregateCities(long tenantId) {
    String url = baseUrl + "/" + indexAlias + "/_search";
    ObjectNode root = MAPPER.createObjectNode();
    root.put("size", 0);
    ObjectNode bool = root.putObject("query").putObject("bool");
    ArrayNode filters = bool.putArray("filter");
    filters.addObject().putObject("term").put("tenantId", tenantId);
    filters.addObject().putObject("term").put("status", ListingSearchDocument.STATUS_PUBLISHED);
    ObjectNode terms = root.putObject("aggs").putObject("cities").putObject("terms");
    terms.put("field", "cityCode");
    terms.put("size", 100);
    root.path("aggs").path("cities");

    try {
      HttpResponse<String> resp = send("POST", url, MAPPER.writeValueAsString(root));
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new IllegalStateException("ES city agg failed with HTTP " + resp.statusCode() + ": " + resp.body());
      }
      JsonNode buckets = MAPPER.readTree(resp.body()).path("aggregations").path("cities").path("buckets");
      List<CityCount> out = new ArrayList<>();
      for (JsonNode b : buckets) {
        String code = b.path("key").asText("");
        if (!code.isBlank()) {
          out.add(new CityCount(code, code, b.path("doc_count").asLong(0L)));
        }
      }
      return out;
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new IllegalStateException("Failed to aggregate cities in Elasticsearch", ex);
    }
  }

  @Override
  public void switchReadAlias(String newPhysicalIndex, String aliasName) {
    ObjectNode root = MAPPER.createObjectNode();
    ArrayNode actions = root.putArray("actions");
    actions.addObject().putObject("remove").put("index", "*").put("alias", aliasName);
    actions.addObject().putObject("add").put("index", newPhysicalIndex).put("alias", aliasName);
    try {
      HttpResponse<String> resp = send("POST", baseUrl + "/_aliases", MAPPER.writeValueAsString(root));
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new IllegalStateException("ES alias swap failed with HTTP " + resp.statusCode() + ": " + resp.body());
      }
    } catch (IOException | InterruptedException ex) {
      if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new IllegalStateException("Failed to swap Elasticsearch alias", ex);
    }
  }

  /** Package-visible for unit testing the exact ES JSON payload with {@code geo_distance} ring. */
  ObjectNode toEsDocument(ListingSearchDocument d) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put("tenantId", d.tenantId());
    node.put("resourceUnitId", d.listingId());
    node.put("assetId", d.assetId());
    node.put("resourceCode", d.listingNo());
    node.put("title", d.title());
    node.put("status", d.status());
    node.put("sourceVersion", d.sourceVersion());
    if (d.sourceEventId() != null) node.put("sourceEventId", d.sourceEventId());
    if (d.resourceType() != null) node.put("resourceType", d.resourceType());
    if (d.cityCode() != null) node.put("cityCode", d.cityCode());
    if (d.cityName() != null) node.put("cityName", d.cityName());
    if (d.districtName() != null) node.put("districtName", d.districtName());
    if (d.nearbyLandmark() != null) node.put("nearbyLandmark", d.nearbyLandmark());
    if (d.monthlyRent() != null) node.put("monthlyRent", d.monthlyRent());
    if (d.area() != null) node.put("area", d.area());
    if (d.orientation() != null) node.put("orientation", d.orientation());
    if (d.distanceMeters() != null) node.put("distanceMeters", d.distanceMeters());
    if (d.highlights() != null) node.put("highlights", d.highlights());
    if (d.hasGeoPoint()) {
      ObjectNode loc = node.putObject("location");
      loc.put("lat", d.latitude());
      loc.put("lon", d.longitude());
    }
    return node;
  }

  ObjectNode buildSearchRequestBody(ListingSearchQuery q) {
    ObjectNode root = MAPPER.createObjectNode();
    int safePage = Math.max(1, q.pageNo());
    int safeSize = Math.min(100, Math.max(1, q.pageSize()));
    root.put("from", (safePage - 1) * safeSize);
    root.put("size", safeSize);

    ObjectNode bool = root.putObject("query").putObject("bool");
    ArrayNode filters = bool.putArray("filter");
    // Mandatory tenant isolation + logical tombstone exclusion
    filters.addObject().putObject("term").put("tenantId", q.tenantId());
    filters.addObject().putObject("term").put("status", ListingSearchDocument.STATUS_PUBLISHED);

    if (q.cityCode() != null && !q.cityCode().isBlank()) {
      filters.addObject().putObject("term").put("cityCode", q.cityCode().trim().toUpperCase(Locale.ROOT));
    }
    if (q.resourceType() != null && !q.resourceType().isBlank()) {
      filters.addObject().putObject("term").put("resourceType", q.resourceType().trim());
    }
    if (q.orientations() != null && !q.orientations().isEmpty()) {
      ArrayNode terms = filters.addObject().putObject("terms").putArray("orientation");
      q.orientations().stream()
          .map(s -> s.trim().toUpperCase(Locale.ROOT))
          .filter(s -> !s.isEmpty())
          .forEach(terms::add);
    }
    if (q.priceMin() != null || q.priceMax() != null) {
      ObjectNode range = filters.addObject().putObject("range").putObject("monthlyRent");
      if (q.priceMin() != null) range.put("gte", q.priceMin());
      if (q.priceMax() != null) range.put("lte", q.priceMax());
    }

    boolean useGeo = q.userLat() != null && q.userLng() != null;
    if (useGeo) {
      if (q.maxDistanceMeters() != null) {
        ObjectNode gd = filters.addObject().putObject("geo_distance");
        gd.put("distance", q.maxDistanceMeters() + "m");
        ObjectNode loc = gd.putObject("location");
        loc.put("lat", q.userLat());
        loc.put("lon", q.userLng());
      }
      if (q.minDistanceMeters() != null && q.minDistanceMeters() > 0) {
        ObjectNode mustNot = bool.putArray("must_not").addObject().putObject("geo_distance");
        mustNot.put("distance", q.minDistanceMeters() + "m");
        ObjectNode loc = mustNot.putObject("location");
        loc.put("lat", q.userLat());
        loc.put("lon", q.userLng());
      }
    } else if (q.minDistanceMeters() != null || q.maxDistanceMeters() != null) {
      ObjectNode range = filters.addObject().putObject("range").putObject("distanceMeters");
      if (q.minDistanceMeters() != null) range.put("gte", q.minDistanceMeters());
      if (q.maxDistanceMeters() != null) range.put("lte", q.maxDistanceMeters());
    }

    if (q.keyword() != null && !q.keyword().isBlank()) {
      ObjectNode mm = bool.putArray("must").addObject().putObject("multi_match");
      mm.put("query", q.keyword().trim());
      ArrayNode fields = mm.putArray("fields");
      fields.add("title");
      fields.add("resourceCode");
      fields.add("districtName");
      fields.add("nearbyLandmark");
      fields.add("highlights");
    }

    ArrayNode sort = root.putArray("sort");
    String sortBy = q.sortBy() == null ? "DEFAULT" : q.sortBy().trim().toUpperCase(Locale.ROOT);
    switch (sortBy) {
      case "PRICE_ASC" -> sort.addObject().put("monthlyRent", "asc");
      case "PRICE_DESC" -> sort.addObject().put("monthlyRent", "desc");
      case "AREA_DESC" -> sort.addObject().put("area", "desc");
      case "DISTANCE_ASC" -> {
        if (useGeo) {
          ObjectNode gd = sort.addObject().putObject("_geo_distance");
          ObjectNode loc = gd.putObject("location");
          loc.put("lat", q.userLat());
          loc.put("lon", q.userLng());
          gd.put("order", "asc");
          gd.put("unit", "m");
        } else {
          sort.addObject().put("distanceMeters", "asc");
        }
      }
      default -> sort.addObject().put("resourceUnitId", "desc");
    }
    return root;
  }

  private List<ListingSearchHit> parseSearchHits(String json, boolean useGeo) throws IOException {
    JsonNode hits = MAPPER.readTree(json).path("hits").path("hits");
    List<ListingSearchHit> result = new ArrayList<>();
    for (JsonNode h : hits) {
      JsonNode src = h.path("_source");
      JsonNode loc = src.path("location");
      ListingSearchDocument doc = new ListingSearchDocument(
          src.path("tenantId").asLong(),
          src.path("resourceUnitId").asLong(),
          src.path("resourceCode").asText(),
          src.path("assetId").asLong(),
          src.path("title").asText(),
          src.path("status").asText(ListingSearchDocument.STATUS_PUBLISHED),
          textOrNull(src, "sourceEventId"),
          src.path("sourceVersion").asLong(0L),
          textOrNull(src, "resourceType"),
          textOrNull(src, "cityCode"),
          textOrNull(src, "cityName"),
          textOrNull(src, "districtName"),
          decimalOrNull(src, "monthlyRent"),
          decimalOrNull(src, "area"),
          textOrNull(src, "orientation"),
          src.hasNonNull("distanceMeters") ? src.path("distanceMeters").asInt() : null,
          textOrNull(src, "nearbyLandmark"),
          loc.hasNonNull("lon") ? loc.path("lon").decimalValue() : null,
          loc.hasNonNull("lat") ? loc.path("lat").decimalValue() : null,
          textOrNull(src, "highlights"));
      Integer distFromUser = null;
      if (useGeo && h.has("sort") && h.path("sort").isArray() && !h.path("sort").isEmpty()
          && h.path("sort").get(0).isNumber()) {
        distFromUser = (int) Math.round(h.path("sort").get(0).asDouble());
      }
      result.add(new ListingSearchHit(doc, distFromUser));
    }
    return result;
  }

  private HttpResponse<String> send(String method, String url, String body)
      throws IOException, InterruptedException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(5))
        .header("Content-Type", "application/json")
        .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    if (apiKeyHeader != null) {
      b.header("Authorization", apiKeyHeader);
    }
    return httpClient.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static String textOrNull(JsonNode node, String field) {
    return node.hasNonNull(field) ? node.path(field).asText() : null;
  }

  private static BigDecimal decimalOrNull(JsonNode node, String field) {
    return node.hasNonNull(field) && node.path(field).isNumber() ? node.path(field).decimalValue() : null;
  }
}
