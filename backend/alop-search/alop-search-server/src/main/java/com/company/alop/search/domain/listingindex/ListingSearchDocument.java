package com.company.alop.search.domain.listingindex;

import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.service.KeywordTokenizer;

/**
 * Specialized domain projection model for {@code LISTING} search documents.
 */
public record ListingSearchDocument(
    long tenantId,
    long listingId,
    String listingNo,
    long assetId,
    String title,
    String status,
    String sourceEventId,
    long sourceVersion) {

  public static final String DOC_TYPE = "LISTING";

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
    status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase(java.util.Locale.ROOT);
  }

  public VersionedSearchDocument toSearchDocument() {
    String keywords = KeywordTokenizer.joinKeywords(
        listingNo,
        title,
        status,
        "asset:" + assetId);
    return new VersionedSearchDocument(
        tenantId, DOC_TYPE, listingId, title, keywords, status, sourceEventId, sourceVersion);
  }
}
