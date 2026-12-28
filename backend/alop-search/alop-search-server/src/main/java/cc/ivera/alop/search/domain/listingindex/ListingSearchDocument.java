package cc.ivera.alop.search.domain.listingindex;

import cc.ivera.alop.search.domain.model.VersionedSearchDocument;
import cc.ivera.alop.search.domain.service.KeywordTokenizer;
import java.math.BigDecimal;
import java.util.Locale;

/**
 * Specialized domain projection model for {@code LISTING} search documents.
 *
 * <p>Uses logical {@code status} ({@code PUBLISHED} / {@code OFFLINE}) as a tombstone so
 * delayed out-of-order {@code PUBLISHED} events with lower {@code sourceVersion} never
 * resurrect taken-down listings under Elasticsearch {@code version_type=external_gte}.
 */
public record ListingSearchDocument(
    long tenantId,
    long listingId,
    String listingNo,
    long assetId,
    String title,
    String status,
    String sourceEventId,
    long sourceVersion,
    String resourceType,
    String cityCode,
    String cityName,
    String districtName,
    BigDecimal monthlyRent,
    BigDecimal area,
    String orientation,
    Integer distanceMeters,
    String nearbyLandmark,
    BigDecimal longitude,
    BigDecimal latitude,
    String highlights,
    String coverUrl,
    Boolean prelisted,
    String prelistingNo,
    String availableFromDate,
    BigDecimal prelistAskingRent,
    Boolean incumbentCanBid) {

  public static final String DOC_TYPE = "LISTING";
  public static final String STATUS_PUBLISHED = "PUBLISHED";
  public static final String STATUS_OFFLINE = "OFFLINE";

  /** Backwards-compatible minimal constructor for existing callers and tests. */
  public ListingSearchDocument(
      long tenantId,
      long listingId,
      String listingNo,
      long assetId,
      String title,
      String status,
      String sourceEventId,
      long sourceVersion) {
    this(tenantId, listingId, listingNo, assetId, title, status, sourceEventId, sourceVersion,
        null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null);
  }

  /** Backwards-compatible 20-arg constructor without coverUrl. */
  public ListingSearchDocument(
      long tenantId,
      long listingId,
      String listingNo,
      long assetId,
      String title,
      String status,
      String sourceEventId,
      long sourceVersion,
      String resourceType,
      String cityCode,
      String cityName,
      String districtName,
      BigDecimal monthlyRent,
      BigDecimal area,
      String orientation,
      Integer distanceMeters,
      String nearbyLandmark,
      BigDecimal longitude,
      BigDecimal latitude,
      String highlights) {
    this(tenantId, listingId, listingNo, assetId, title, status, sourceEventId, sourceVersion,
        resourceType, cityCode, cityName, districtName, monthlyRent, area, orientation,
        distanceMeters, nearbyLandmark, longitude, latitude, highlights, null,
        null, null, null, null, null);
  }

  /** Backwards-compatible 21-arg constructor without prelisting fields. */
  public ListingSearchDocument(
      long tenantId,
      long listingId,
      String listingNo,
      long assetId,
      String title,
      String status,
      String sourceEventId,
      long sourceVersion,
      String resourceType,
      String cityCode,
      String cityName,
      String districtName,
      BigDecimal monthlyRent,
      BigDecimal area,
      String orientation,
      Integer distanceMeters,
      String nearbyLandmark,
      BigDecimal longitude,
      BigDecimal latitude,
      String highlights,
      String coverUrl) {
    this(tenantId, listingId, listingNo, assetId, title, status, sourceEventId, sourceVersion,
        resourceType, cityCode, cityName, districtName, monthlyRent, area, orientation,
        distanceMeters, nearbyLandmark, longitude, latitude, highlights, coverUrl,
        null, null, null, null, null);
  }

  public ListingSearchDocument {
    if (tenantId <= 0 || listingId <= 0 || assetId <= 0) {
      throw new IllegalArgumentException("tenantId, listingId, and assetId must be positive");
    }
    if (listingNo == null || listingNo.isBlank()) {
      throw new IllegalArgumentException("listingNo must not be blank");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
    listingNo = listingNo.trim();
    title = (title == null || title.isBlank()) ? listingNo : title.trim();
    status = (status == null || status.isBlank()) ? STATUS_PUBLISHED : status.trim().toUpperCase(Locale.ROOT);
    resourceType = trimToNull(resourceType);
    cityCode = trimToNull(cityCode) == null ? null : cityCode.trim().toUpperCase(Locale.ROOT);
    cityName = trimToNull(cityName);
    districtName = trimToNull(districtName);
    orientation = trimToNull(orientation) == null ? null : orientation.trim().toUpperCase(Locale.ROOT);
    nearbyLandmark = trimToNull(nearbyLandmark);
    highlights = trimToNull(highlights);
    coverUrl = trimToNull(coverUrl);
    prelistingNo = trimToNull(prelistingNo);
    availableFromDate = trimToNull(availableFromDate);
  }

  public ListingSearchDocument withPrelisting(
      String prelistingNo,
      String availableFromDate,
      BigDecimal prelistAskingRent,
      boolean incumbentCanBid) {
    return new ListingSearchDocument(
        tenantId, listingId, listingNo, assetId, title, status, sourceEventId, sourceVersion,
        resourceType, cityCode, cityName, districtName, monthlyRent, area, orientation,
        distanceMeters, nearbyLandmark, longitude, latitude, highlights, coverUrl,
        Boolean.TRUE, prelistingNo, availableFromDate, prelistAskingRent, incumbentCanBid);
  }

  public ListingSearchDocument withoutPrelisting() {
    return new ListingSearchDocument(
        tenantId, listingId, listingNo, assetId, title, status, sourceEventId, sourceVersion,
        resourceType, cityCode, cityName, districtName, monthlyRent, area, orientation,
        distanceMeters, nearbyLandmark, longitude, latitude, highlights, coverUrl,
        Boolean.FALSE, null, null, null, Boolean.FALSE);
  }

  public boolean isOffline() {
    return STATUS_OFFLINE.equals(status) || "SOLD".equals(status);
  }

  public boolean hasGeoPoint() {
    return latitude != null && longitude != null;
  }

  public String documentId() {
    return tenantId + ":" + listingId;
  }

  public VersionedSearchDocument toSearchDocument() {
    String keywords = KeywordTokenizer.joinKeywords(
        listingNo,
        title,
        status,
        cityName == null ? "" : cityName,
        districtName == null ? "" : districtName,
        nearbyLandmark == null ? "" : nearbyLandmark,
        highlights == null ? "" : highlights,
        "asset:" + assetId);
    return new VersionedSearchDocument(
        tenantId, DOC_TYPE, listingId, title, keywords, status, sourceEventId, sourceVersion);
  }

  private static String trimToNull(String value) {
    if (value == null) return null;
    String t = value.trim();
    return t.isEmpty() ? null : t;
  }
}
