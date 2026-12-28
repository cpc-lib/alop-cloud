package cc.ivera.alop.search.infrastructure.integration;

import cc.ivera.alop.search.domain.listingindex.ListingSearchDocument;
import java.math.BigDecimal;
import java.util.List;

/**
 * Port for versioned listing read-model indexing and querying (Elasticsearch / InMemory).
 *
 * <p>Implementations MUST enforce:
 * <ul>
 *   <li>Monotonic external versioning ({@code version_type=external_gte}) so stale events are ignored.</li>
 *   <li>Logical offline tombstones ({@code status=OFFLINE}) rather than physical deletes.</li>
 *   <li>Mandatory {@code tenantId} and {@code status=PUBLISHED} filtering on search queries.</li>
 * </ul>
 */
public interface SearchListingGateway {

  record ListingSearchQuery(
      long tenantId,
      String cityCode,
      String resourceType,
      BigDecimal priceMin,
      BigDecimal priceMax,
      List<String> orientations,
      Integer minDistanceMeters,
      Integer maxDistanceMeters,
      Double userLat,
      Double userLng,
      String keyword,
      String sortBy,
      int pageNo,
      int pageSize) {}

  record ListingSearchHit(
      ListingSearchDocument document,
      Integer distanceMetersFromUser) {}

  record CityCount(
      String cityCode,
      String cityName,
      long listingCount) {}

  record BucketCount(
      String code,
      String label,
      long count) {}

  record RangeBucketCount(
      String label,
      Double min,
      Double max,
      long count) {}

  record DashboardKpi(
      long publishedCount,
      long offlineCount,
      double totalArea,
      double avgMonthlyRent,
      double avgRentPerSqm,
      int cityCount) {}

  record ListingDashboardStats(
      DashboardKpi kpi,
      List<CityCount> cities,
      List<BucketCount> resourceTypes,
      List<RangeBucketCount> priceBuckets,
      List<BucketCount> orientations,
      List<RangeBucketCount> distanceBands) {}

  record PrelistingUpdate(
      long tenantId,
      long resourceUnitId,
      String prelistingNo,
      String availableFromDate,
      BigDecimal askingMonthlyRent,
      boolean incumbentCanBid,
      String sourceEventId,
      long aggregateVersion) {}

  /**
   * Indexes or logically updates a listing using {@code external_gte} semantics.
   *
   * @return {@code true} if written, {@code false} if rejected as stale (HTTP 409)
   */
  boolean upsertVersioned(ListingSearchDocument document);

  /**
   * Partially overlays pre-listing metadata onto an existing listing document
   * without overwriting cover image, title, geo point, or highlights.
   */
  default boolean markPrelisted(PrelistingUpdate update) {
    return false;
  }

  /**
   * Clears pre-listing badge flags on an existing listing document when a pre-listing
   * is {@code AWARDED} or {@code CANCELLED}, without overwriting cover image or geo fields.
   */
  default boolean clearPrelisted(long tenantId, long resourceUnitId) {
    return false;
  }

  List<ListingSearchHit> searchPublished(ListingSearchQuery query);

  List<CityCount> aggregateCities(long tenantId);

  ListingDashboardStats aggregateDashboard(long tenantId, String cityCode, String resourceType);

  /** Atomically points the read alias to a newly built index during zero-downtime reindex. */
  void switchReadAlias(String newPhysicalIndex, String aliasName);
}
