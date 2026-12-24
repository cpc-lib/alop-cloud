package com.company.alop.search.domain.agreementindex;

import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.service.KeywordTokenizer;

/**
 * Specialized domain projection model for {@code AGREEMENT} search documents.
 */
public record AgreementSearchDocument(
    long tenantId,
    long agreementId,
    String agreementNo,
    long customerId,
    String status,
    String closureReason,
    String sourceEventId,
    long sourceVersion) {

  public static final String DOC_TYPE = "AGREEMENT";

  public AgreementSearchDocument {
    if (tenantId <= 0 || agreementId <= 0 || customerId <= 0) {
      throw new IllegalArgumentException("tenantId, agreementId, and customerId must be positive");
    }
    if (agreementNo == null || agreementNo.isBlank()) {
      throw new IllegalArgumentException("agreementNo must not be blank");
    }
    if (sourceVersion < 0) {
      throw new IllegalArgumentException("sourceVersion must be non-negative");
    }
    agreementNo = agreementNo.trim();
    status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase(java.util.Locale.ROOT);
    closureReason = closureReason == null ? null : closureReason.trim();
  }

  public VersionedSearchDocument toSearchDocument() {
    String keywords = KeywordTokenizer.joinKeywords(
        agreementNo,
        status,
        closureReason,
        "customer:" + customerId);
    return new VersionedSearchDocument(
        tenantId, DOC_TYPE, agreementId, agreementNo, keywords, status, sourceEventId, sourceVersion);
  }
}
