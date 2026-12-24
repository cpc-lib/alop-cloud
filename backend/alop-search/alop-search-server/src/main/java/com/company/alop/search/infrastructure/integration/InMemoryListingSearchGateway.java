package com.company.alop.search.infrastructure.integration;

import com.company.alop.search.domain.listingindex.ListingSearchDocument;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe in-memory {@link SearchListingGateway} replicating Elasticsearch
 * {@code external_gte} versioning, logical offline tombstones, geo-distance ring
 * filtering, and city terms aggregation for tests and local dev without ES.
 */
public class InMemoryListingSearchGateway implements SearchListingGateway {

  private final Map<String, ListingSearchDocument> docs = new ConcurrentHashMap<>();

  @Override
  public boolean upsertVersioned(ListingSearchDocument incoming) {
    Objects.requireNonNull(incoming, "incoming must not be null");
    AtomicBoolean applied = new AtomicBoolean(false);
    docs.compute(incoming.documentId(), (key, existing) -> {
      if (existing == null || incoming.sourceVersion() >= existing.sourceVersion()) {
        applied.set(true);
        return incoming;
      }
      applied.set(false);
      return existing;
    });
    return applied.get();
  }

  public Optional<ListingSearchDocument> findRaw(long tenantId, long listingId) {
    return Optional.ofNullable(docs.get(tenantId + ":" + listingId));
  }

  @Override
  public List<ListingSearchHit> searchPublished(ListingSearchQuery q) {
    Objects.requireNonNull(q, "query must not be null");
    boolean useGeo = q.userLat() != null && q.userLng() != null;
    String cityFilter = q.cityCode() == null || q.cityCode().isBlank()
        ? null : q.cityCode().trim().toUpperCase(Locale.ROOT);
    String typeFilter = q.resourceType() == null || q.resourceType().isBlank()
        ? null : q.resourceType().trim();
    List<String> orientations = q.orientations() == null ? List.of()
        : q.orientations().stream().map(s -> s.trim().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty()).toList();
    String kw = q.keyword() == null || q.keyword().isBlank() ? null : q.keyword().trim().toLowerCase(Locale.ROOT);

    List<ListingSearchHit> hits = new ArrayList<>();
    for (ListingSearchDocument d : docs.values()) {
      if (d.tenantId() != q.tenantId()) continue;
      if (!ListingSearchDocument.STATUS_PUBLISHED.equals(d.status())) continue;
      if (cityFilter != null && (d.cityCode() == null || !d.cityCode().equals(cityFilter))) continue;
      if (typeFilter != null && (d.resourceType() == null || !d.resourceType().equals(typeFilter))) continue;
      if (q.priceMin() != null && (d.monthlyRent() == null || d.monthlyRent().compareTo(q.priceMin()) < 0)) continue;
      if (q.priceMax() != null && (d.monthlyRent() == null || d.monthlyRent().compareTo(q.priceMax()) > 0)) continue;
      if (!orientations.isEmpty() && (d.orientation() == null || !orientations.contains(d.orientation()))) continue;

      Integer dist = null;
      if (useGeo) {
        dist = d.hasGeoPoint()
            ? haversineMeters(q.userLat(), q.userLng(), d.latitude().doubleValue(), d.longitude().doubleValue())
            : null;
        if (q.minDistanceMeters() != null && (dist == null || dist < q.minDistanceMeters())) continue;
        if (q.maxDistanceMeters() != null && (dist == null || dist > q.maxDistanceMeters())) continue;
      } else {
        Integer lmDist = d.distanceMeters();
        if (q.minDistanceMeters() != null && (lmDist == null || lmDist < q.minDistanceMeters())) continue;
        if (q.maxDistanceMeters() != null && (lmDist == null || lmDist > q.maxDistanceMeters())) continue;
      }

      if (kw != null) {
        String hay = ((d.title() == null ? "" : d.title()) + " "
            + (d.listingNo() == null ? "" : d.listingNo()) + " "
            + (d.cityName() == null ? "" : d.cityName()) + " "
            + (d.districtName() == null ? "" : d.districtName()) + " "
            + (d.nearbyLandmark() == null ? "" : d.nearbyLandmark()) + " "
            + (d.highlights() == null ? "" : d.highlights())).toLowerCase(Locale.ROOT);
        if (!hay.contains(kw)) continue;
      }
      hits.add(new ListingSearchHit(d, dist));
    }

    String sort = q.sortBy() == null ? "DEFAULT" : q.sortBy().trim().toUpperCase(Locale.ROOT);
    switch (sort) {
      case "PRICE_ASC" -> hits.sort(Comparator.comparing(
          h -> h.document().monthlyRent(), Comparator.nullsLast(Comparator.naturalOrder())));
      case "PRICE_DESC" -> hits.sort(Comparator.comparing(
          h -> h.document().monthlyRent(), Comparator.nullsLast(Comparator.reverseOrder())));
      case "AREA_DESC" -> hits.sort(Comparator.comparing(
          h -> h.document().area(), Comparator.nullsLast(Comparator.reverseOrder())));
      case "DISTANCE_ASC" -> hits.sort(Comparator.comparing(
          h -> useGeo ? h.distanceMetersFromUser() : h.document().distanceMeters(),
          Comparator.nullsLast(Comparator.naturalOrder())));
      default -> hits.sort(Comparator.comparingLong((ListingSearchHit h) -> h.document().listingId()).reversed());
    }

    int page = Math.max(1, q.pageNo());
    int size = Math.min(100, Math.max(1, q.pageSize()));
    int from = (page - 1) * size;
    if (from >= hits.size()) return List.of();
    return hits.subList(from, Math.min(hits.size(), from + size));
  }

  @Override
  public List<CityCount> aggregateCities(long tenantId) {
    Map<String, CityCount> counts = new HashMap<>();
    for (ListingSearchDocument d : docs.values()) {
      if (d.tenantId() != tenantId) continue;
      if (!ListingSearchDocument.STATUS_PUBLISHED.equals(d.status())) continue;
      if (d.cityCode() == null || d.cityCode().isBlank()) continue;
      counts.compute(d.cityCode(), (code, cur) -> cur == null
          ? new CityCount(code, d.cityName() == null ? code : d.cityName(), 1L)
          : new CityCount(code, cur.cityName(), cur.listingCount() + 1L));
    }
    return counts.values().stream()
        .sorted(Comparator.comparingLong(CityCount::listingCount).reversed()
            .thenComparing(CityCount::cityCode))
        .toList();
  }

  @Override
  public void switchReadAlias(String newPhysicalIndex, String aliasName) {
    // No-op for single in-memory store
  }

  static int haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double r = 6_371_000.0;
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
        + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
        * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return (int) Math.round(r * c);
  }
}
