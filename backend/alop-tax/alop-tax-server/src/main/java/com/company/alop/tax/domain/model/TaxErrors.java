package com.company.alop.tax.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

public final class TaxErrors {
  public static final ErrorDefinition INVALID_RULE =
      new ErrorDefinition("TAX_RULE_INVALID_PARAMS", 400, false, "Tax rule parameters are invalid");
  public static final ErrorDefinition IMMUTABLE_RULE =
      new ErrorDefinition("TAX_RULE_IMMUTABLE", 409, false, "Published tax rule is immutable");

  private TaxErrors() {
  }
}
