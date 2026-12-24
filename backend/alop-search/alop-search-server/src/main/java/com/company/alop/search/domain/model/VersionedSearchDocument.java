package com.company.alop.search.domain.model;

import java.util.Locale;

/**
 * Immutable pure-domain search projection document guarded by monotonic {@code sourceVersion}
 * and strict tenant ownership.
 */
public record VersionedSearchDocument(
    long tenantId,
    String docType,
    long docId,
    String title,
    String keywords,
    String status,
    String sourceEventId,
    long sourceVersion) {

  public static final int MAX_TITLE_LENGTH = 512;
  public static final int MAX_STATUS_LENGTH = 32;
  public static final int MAX_EVENT_ID_LENGTH = 64;

  public VersionedSearchDocument {
    if (tenantId <= 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": tenantId must be positive");
    }
    if (docId <= 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": docId must be positive");
    }
    if (docType == null || docType.isBlank()) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": docType must not be blank");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException(
          SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": sourceVersion must be non-negative");
    }
    docType = docType.trim().toUpperCase(Locale.ROOT);
    title = truncate(title == null ? "" : title.trim(), MAX_TITLE_LENGTH);
    keywords = keywords == null ? null : keywords.trim();
    status = truncate(
        (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase(Locale.ROOT),
        MAX_STATUS_LENGTH);
    sourceEventId = (sourceEventId == null || sourceEventId.isBlank())
        ? null
        : truncate(sourceEventId.trim(), MAX_EVENT_ID_LENGTH);
  }

  public String naturalKey() {
    return tenantId + ":" + docType + ":" + docId;
  }

  public boolean belongsToTenant(long expectedTenantId) {
    return this.tenantId == expectedTenantId;
  }

  /**
   * Monotonic version guard: returns {@code true} when {@code this} document can be applied
   * on top of {@code existing} (i.e. {@code existing} is null or {@code this.sourceVersion >= existing.sourceVersion}).
   */
  public boolean canApplyOver(VersionedSearchDocument existing) {
    if (existing == null) {
      return true;
    }
    if (!this.belongsToTenant(existing.tenantId())) {
      throw new IllegalStateException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": cannot compare documents across tenants");
    }
    if (!this.docType.equals(existing.docType) || this.docId != existing.docId) {
      throw new IllegalArgumentException(
          SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": natural keys do not match");
    }
    return this.sourceVersion >= existing.sourceVersion;
  }

  public VersionedSearchDocument withStatus(String newStatus, String eventId, long newVersion) {
    if (newVersion < this.sourceVersion) {
      throw new IllegalStateException(
          SearchErrorCode.STALE_DOCUMENT_VERSION + ": incoming version " + newVersion
              + " is older than current version " + this.sourceVersion);
    }
    return new VersionedSearchDocument(tenantId, docType, docId, title, keywords, newStatus, eventId, newVersion);
  }

  private static String truncate(String value, int maxLen) {
    return value.length() <= maxLen ? value : value.substring(0, maxLen);
  }
}
