package com.company.alop.search.domain.specification;

import com.company.alop.search.domain.model.SearchErrorCode;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import java.util.Locale;

/**
 * Pure domain query/filter specification for tenant-isolated search documents.
 */
public record SearchFilterSpecification(
    long tenantId,
    String docType,
    String query,
    String status,
    Long minSourceVersion,
    int limit) {

  public static final int DEFAULT_LIMIT = 200;
  public static final int MAX_LIMIT = 500;

  public SearchFilterSpecification {
    if (tenantId <= 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_QUERY + ": tenantId must be positive");
    }
    docType = normalizeUpper(docType);
    status = normalizeUpper(status);
    query = (query == null || query.isBlank()) ? null : query.trim();
    if (minSourceVersion != null && minSourceVersion < 0) {
      throw new IllegalArgumentException(
          SearchErrorCode.INVALID_SEARCH_QUERY + ": minSourceVersion must be non-negative");
    }
    if (limit <= 0) {
      limit = DEFAULT_LIMIT;
    } else if (limit > MAX_LIMIT) {
      limit = MAX_LIMIT;
    }
  }

  public boolean matches(VersionedSearchDocument doc) {
    if (doc == null || !doc.belongsToTenant(tenantId)) {
      return false;
    }
    if (docType != null && !docType.equals(doc.docType())) {
      return false;
    }
    if (status != null && !status.equals(doc.status())) {
      return false;
    }
    if (minSourceVersion != null && doc.sourceVersion() < minSourceVersion) {
      return false;
    }
    if (query != null) {
      String needle = query.toLowerCase(Locale.ROOT);
      String title = doc.title() == null ? "" : doc.title().toLowerCase(Locale.ROOT);
      String keywords = doc.keywords() == null ? "" : doc.keywords().toLowerCase(Locale.ROOT);
      return title.contains(needle) || keywords.contains(needle);
    }
    return true;
  }

  public String normalizedLikePattern() {
    if (query == null) {
      return null;
    }
    String escaped = query.toLowerCase(Locale.ROOT)
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_");
    return "%" + escaped + "%";
  }

  private static String normalizeUpper(String raw) {
    return (raw == null || raw.isBlank()) ? null : raw.trim().toUpperCase(Locale.ROOT);
  }
}
