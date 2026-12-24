package com.company.alop.search.api.enums;

import java.util.Locale;

/**
 * Lifecycle status stored on a projected search document.
 */
public enum SearchDocumentStatus {
  ACTIVE,
  CLOSED,
  SOLD,
  ARCHIVED;

  public static SearchDocumentStatus fromCode(String code) {
    if (code == null || code.isBlank()) {
      return ACTIVE;
    }
    return SearchDocumentStatus.valueOf(code.trim().toUpperCase(Locale.ROOT));
  }
}
