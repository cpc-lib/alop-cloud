package com.company.alop.search.api.dto;

/**
 * Published query contract for tenant-isolated search requests.
 */
public record SearchQueryRequest(
    long tenantId,
    String docType,
    String query,
    String status,
    int page,
    int size) {

  public static final int MAX_PAGE_SIZE = 500;
  public static final int DEFAULT_PAGE_SIZE = 20;

  public SearchQueryRequest {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (page < 0) {
      throw new IllegalArgumentException("page must be non-negative");
    }
    if (size <= 0) {
      size = DEFAULT_PAGE_SIZE;
    } else if (size > MAX_PAGE_SIZE) {
      size = MAX_PAGE_SIZE;
    }
    docType = normalizeOptional(docType);
    query = query == null ? null : query.trim();
    status = normalizeOptional(status);
  }

  private static String normalizeOptional(String value) {
    return (value == null || value.isBlank()) ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
  }
}
