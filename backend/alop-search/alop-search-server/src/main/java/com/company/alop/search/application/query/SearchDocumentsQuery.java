package com.company.alop.search.application.query;

/**
 * Application query object for searching tenant-isolated projection documents.
 */
public record SearchDocumentsQuery(
    long tenantId,
    String docType,
    String query,
    String status,
    int limit) {

  public SearchDocumentsQuery {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    limit = limit <= 0 ? 200 : Math.min(limit, 500);
  }
}
