package com.company.alop.iam.api.enums;

/** Row-level data scope types supported by ALOP Cloud V7.0. */
public enum DataScopeType {
  SELF_ONLY(1),
  TEAM_ONLY(2),
  ORG_ONLY(3),
  ORG_AND_CHILD(4),
  ALL(5);

  private final int breadth;

  DataScopeType(int breadth) {
    this.breadth = breadth;
  }

  public int breadth() {
    return breadth;
  }

  /** Returns the broader of this scope and {@code other}. */
  public DataScopeType mergeBroader(DataScopeType other) {
    if (other == null) {
      return this;
    }
    return other.breadth > this.breadth ? other : this;
  }

  public static DataScopeType fromCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("DataScopeType code is required");
    }
    return DataScopeType.valueOf(code.trim().toUpperCase());
  }
}
