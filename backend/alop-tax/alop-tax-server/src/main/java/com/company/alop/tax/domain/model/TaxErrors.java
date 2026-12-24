package com.company.alop.tax.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

public final class TaxErrors {
  public static final ErrorDefinition INVALID_RULE =
      new ErrorDefinition("TAX_RULE_INVALID_PARAMS", 400, false, "Tax rule parameters are invalid");
  public static final ErrorDefinition IMMUTABLE_RULE =
      new ErrorDefinition("TAX_RULE_IMMUTABLE", 409, false, "Published tax rule is immutable");
  public static final ErrorDefinition INTERVAL_OVERLAP =
      new ErrorDefinition("TAX_RULE_INTERVAL_OVERLAP", 409, false, "Tax rule effective interval overlaps an existing active rule");
  public static final ErrorDefinition VERSION_CONFLICT =
      new ErrorDefinition("TAX_RULE_VERSION_CONFLICT", 409, false, "Tax rule version conflict");
  public static final ErrorDefinition CATEGORY_NOT_FOUND =
      new ErrorDefinition("TAX_CATEGORY_NOT_FOUND", 404, false, "Tax category not found");
  public static final ErrorDefinition RULE_NOT_EFFECTIVE =
      new ErrorDefinition("TAX_RULE_NOT_EFFECTIVE", 404, false, "No effective tax rule found at business time");
  public static final ErrorDefinition RULE_FORBIDDEN =
      new ErrorDefinition("TAX_RULE_FORBIDDEN", 403, false, "Access to tax rule is forbidden");
  public static final ErrorDefinition INVALID_TRANSITION =
      new ErrorDefinition("TAX_RULE_INVALID_TRANSITION", 409, false, "Invalid tax rule state transition");

  private TaxErrors() {
  }
}
