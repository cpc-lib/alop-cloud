package com.company.alop.search.domain.resourceindex;

import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.service.KeywordTokenizer;

/**
 * Specialized domain projection model for {@code RESOURCE} search documents.
 */
public record ResourceSearchDocument(
    long tenantId,
    long resourceUnitId,
    long assetId,
    String assetCode,
    String listingNo,
    Long buyerCustomerId,
    String status,
    String sourceEventId,
    long sourceVersion) {

  public static final String DOC_TYPE = "RESOURCE";

  public ResourceSearchDocument {
    if (tenantId <= 0 || resourceUnitId <= 0 || assetId <= 0) {
      throw new IllegalArgumentException("tenantId, resourceUnitId, and assetId must be positive");
    }
    if (assetCode == null || assetCode.isBlank()) {
      throw new IllegalArgumentException("assetCode must not be blank");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
    assetCode = assetCode.trim();
    listingNo = listingNo == null ? null : listingNo.trim();
    status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase(java.util.Locale.ROOT);
  }

  public VersionedSearchDocument toSearchDocument() {
    String title = (listingNo == null || listingNo.isBlank()) ? assetCode : assetCode + " " + listingNo;
    String buyerToken = (buyerCustomerId != null && buyerCustomerId > 0) ? "buyer:" + buyerCustomerId : null;
    String keywords = KeywordTokenizer.joinKeywords(
        assetCode,
        listingNo,
        status,
        "asset:" + assetId,
        buyerToken);
    return new VersionedSearchDocument(
        tenantId, DOC_TYPE, resourceUnitId, title, keywords, status, sourceEventId, sourceVersion);
  }
}
