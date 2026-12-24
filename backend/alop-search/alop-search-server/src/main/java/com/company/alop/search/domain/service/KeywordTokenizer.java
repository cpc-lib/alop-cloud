package com.company.alop.search.domain.service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Pure domain tokenizer extracting deduplicated lowercase keyword tokens
 * and composing canonical keyword strings for search indexing.
 */
public final class KeywordTokenizer {

  private KeywordTokenizer() {}

  public static Set<String> tokenize(String text) {
    Set<String> tokens = new LinkedHashSet<>();
    if (text == null || text.isBlank()) {
      return tokens;
    }
    for (String part : text.trim().toLowerCase(Locale.ROOT).split("[\\s,;]+")) {
      if (!part.isBlank()) {
        tokens.add(part);
      }
    }
    return tokens;
  }

  public static String joinKeywords(String... parts) {
    Set<String> unique = new LinkedHashSet<>();
    if (parts != null) {
      for (String part : parts) {
        if (part != null && !part.isBlank()) {
          for (String token : part.trim().split("\\s+")) {
            if (!token.isBlank()) {
              unique.add(token);
            }
          }
        }
      }
    }
    return String.join(" ", unique);
  }
}
