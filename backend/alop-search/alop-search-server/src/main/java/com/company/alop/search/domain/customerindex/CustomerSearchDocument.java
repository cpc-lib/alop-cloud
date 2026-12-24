package com.company.alop.search.domain.customerindex;

import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.service.KeywordTokenizer;

/**
 * Specialized domain projection model for {@code CUSTOMER} search documents.
 */
public record CustomerSearchDocument(
    long tenantId,
    long customerId,
    String customerCode,
    String displayName,
    String segment,
    String status,
    String sourceEventId,
    long sourceVersion) {

  public static final String DOC_TYPE = "CUSTOMER";

  public CustomerSearchDocument {
    if (tenantId <= 0 || customerId <= 0) {
      throw new IllegalArgumentException("tenantId and customerId must be positive");
    }
    if (customerCode == null || customerCode.isBlank()) {
      throw new IllegalArgumentException("customerCode must not be blank");
    }
    if (displayName == null || displayName.isBlank()) {
      throw new IllegalArgumentException("displayName must not be blank");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
    customerCode = customerCode.trim();
    displayName = displayName.trim();
    segment = segment == null ? null : segment.trim();
    status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase(java.util.Locale.ROOT);
  }

  public VersionedSearchDocument toSearchDocument() {
    String title = displayName + " (" + customerCode + ")";
    String keywords = KeywordTokenizer.joinKeywords(
        customerCode,
        displayName,
        segment,
        status,
        "customer:" + customerId);
    return new VersionedSearchDocument(
        tenantId, DOC_TYPE, customerId, title, keywords, status, sourceEventId, sourceVersion);
  }
}
