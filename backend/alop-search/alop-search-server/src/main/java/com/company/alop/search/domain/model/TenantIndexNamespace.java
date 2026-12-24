package com.company.alop.search.domain.model;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable value object representing a strictly tenant-isolated search index namespace.
 * Format: {@code alop_search_t{tenantId}_v{generation}} or
 * {@code alop_search_t{tenantId}_{docType}_v{generation}}.
 */
public record TenantIndexNamespace(long tenantId, String docType, long generation, String name) {

  private static final Pattern NAMESPACE_PATTERN =
      Pattern.compile("^alop_search_t([1-9][0-9]*)(?:_([a-z]+))?_v([0-9]+)$");

  public TenantIndexNamespace {
    if (tenantId <= 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_QUERY + ": tenantId must be positive");
    }
    if (generation < 0) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_QUERY + ": generation must be non-negative");
    }
    if (docType != null && !docType.isBlank()) {
      docType = docType.trim().toLowerCase(Locale.ROOT);
    } else {
      docType = null;
    }
    String expected = format(tenantId, docType, generation);
    if (name == null || name.isBlank()) {
      name = expected;
    } else if (!expected.equals(name)) {
      throw new IllegalArgumentException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": namespace '" + name + "' does not match " + expected);
    }
  }

  public static TenantIndexNamespace forTenant(long tenantId, long generation) {
    return new TenantIndexNamespace(tenantId, null, generation, format(tenantId, null, generation));
  }

  public static TenantIndexNamespace forDocType(long tenantId, String docType, long generation) {
    String norm = (docType == null || docType.isBlank()) ? null : docType.trim().toLowerCase(Locale.ROOT);
    return new TenantIndexNamespace(tenantId, norm, generation, format(tenantId, norm, generation));
  }

  public static TenantIndexNamespace parse(String rawNamespace) {
    if (rawNamespace == null || rawNamespace.isBlank()) {
      throw new IllegalArgumentException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": namespace must not be blank");
    }
    Matcher matcher = NAMESPACE_PATTERN.matcher(rawNamespace.trim());
    if (!matcher.matches()) {
      throw new IllegalArgumentException(
          SearchErrorCode.TENANT_NAMESPACE_MISMATCH + ": invalid namespace format '" + rawNamespace + "'");
    }
    long tenantId = Long.parseLong(matcher.group(1));
    String docType = matcher.group(2);
    long generation = Long.parseLong(matcher.group(3));
    return new TenantIndexNamespace(tenantId, docType, generation, rawNamespace.trim());
  }

  public boolean belongsToTenant(long candidateTenantId) {
    return this.tenantId == candidateTenantId;
  }

  public TenantIndexNamespace nextGeneration() {
    return new TenantIndexNamespace(tenantId, docType, generation + 1, format(tenantId, docType, generation + 1));
  }

  public String aliasName() {
    return docType == null
        ? "alop_search_t" + tenantId + "_current"
        : "alop_search_t" + tenantId + "_" + docType + "_current";
  }

  private static String format(long tenantId, String docType, long generation) {
    return docType == null
        ? "alop_search_t" + tenantId + "_v" + generation
        : "alop_search_t" + tenantId + "_" + docType + "_v" + generation;
  }
}
