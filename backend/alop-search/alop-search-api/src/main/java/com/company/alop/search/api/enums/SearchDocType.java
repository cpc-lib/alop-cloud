package com.company.alop.search.api.enums;

import java.util.Locale;

/**
 * Supported search document types indexed under tenant-isolated namespaces.
 */
public enum SearchDocType {
  RESOURCE,
  LISTING,
  AGREEMENT,
  CUSTOMER,
  COLLECTION;

  public static SearchDocType fromCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("docType must not be blank");
    }
    return SearchDocType.valueOf(code.trim().toUpperCase(Locale.ROOT));
  }
}
