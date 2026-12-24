package com.company.alop.search.domain.model;

/**
 * Stable domain error codes for search projection and reindex operations.
 */
public enum SearchErrorCode {
  STALE_DOCUMENT_VERSION,
  TENANT_NAMESPACE_MISMATCH,
  INVALID_REINDEX_TRANSITION,
  INVALID_SEARCH_DOCUMENT,
  INVALID_SEARCH_QUERY
}
