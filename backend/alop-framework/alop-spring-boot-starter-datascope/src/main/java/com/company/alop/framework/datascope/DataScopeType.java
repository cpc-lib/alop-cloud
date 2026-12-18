package com.company.alop.framework.datascope;

/**
 * Five standard V7.0 row-level DataScope visibility modes.
 */
public enum DataScopeType {
  ALL,
  ORG_AND_SUB,
  ORG_ONLY,
  TEAM,
  SELF;

  public static DataScopeType fromClaimOrDefault(Object raw, DataScopeType fallback) {
    if (raw instanceof DataScopeType t) {
      return t;
    }
    if (raw instanceof String s && !s.isBlank()) {
      try {
        return DataScopeType.valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
      } catch (IllegalArgumentException ignored) {
        return fallback;
      }
    }
    return fallback;
  }
}
