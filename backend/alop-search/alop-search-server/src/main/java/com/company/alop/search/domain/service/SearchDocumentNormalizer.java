package com.company.alop.search.domain.service;

import com.company.alop.search.domain.model.VersionedSearchDocument;
import java.util.Locale;

/**
 * Pure domain normalizer ensuring consistent casing, whitespace, and length bounds
 * before persisting or comparing search projection documents.
 */
public final class SearchDocumentNormalizer {

  private SearchDocumentNormalizer() {}

  public static VersionedSearchDocument normalize(VersionedSearchDocument doc) {
    if (doc == null) {
      throw new IllegalArgumentException("doc must not be null");
    }
    String normType = normalizeDocType(doc.docType());
    String normTitle = normalizeText(doc.title(), VersionedSearchDocument.MAX_TITLE_LENGTH);
    String normKeywords = doc.keywords() == null ? null : collapseWhitespace(doc.keywords());
    String normStatus = normalizeStatus(doc.status());
    String normEventId = (doc.sourceEventId() == null || doc.sourceEventId().isBlank())
        ? null
        : truncate(doc.sourceEventId().trim(), VersionedSearchDocument.MAX_EVENT_ID_LENGTH);
    return new VersionedSearchDocument(
        doc.tenantId(), normType, doc.docId(), normTitle, normKeywords, normStatus, normEventId, doc.sourceVersion());
  }

  public static String normalizeDocType(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException("docType must not be blank");
    }
    return raw.trim().toUpperCase(Locale.ROOT);
  }

  public static String normalizeStatus(String raw) {
    if (raw == null || raw.isBlank()) {
      return "ACTIVE";
    }
    return truncate(raw.trim().toUpperCase(Locale.ROOT), VersionedSearchDocument.MAX_STATUS_LENGTH);
  }

  public static String normalizeText(String raw, int maxLen) {
    if (raw == null) {
      return "";
    }
    return truncate(collapseWhitespace(raw), maxLen);
  }

  public static String collapseWhitespace(String raw) {
    return raw.trim().replaceAll("\\s+", " ");
  }

  public static String truncate(String value, int maxLen) {
    return value.length() <= maxLen ? value : value.substring(0, maxLen);
  }
}
