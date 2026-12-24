package com.company.alop.tax.api.dto;

import java.util.Objects;

/**
 * Published read contract for a tax category.
 */
public record TaxCategoryDto(
    long id,
    long tenantId,
    String categoryCode,
    String categoryName,
    boolean active) {

  public TaxCategoryDto {
    if (id <= 0 || tenantId < 0) {
      throw new IllegalArgumentException("id must be positive and tenantId must be non-negative");
    }
    Objects.requireNonNull(categoryCode, "categoryCode must not be null");
    Objects.requireNonNull(categoryName, "categoryName must not be null");
    if (categoryCode.isBlank() || categoryName.isBlank()) {
      throw new IllegalArgumentException("categoryCode and categoryName must not be blank");
    }
  }

  public boolean isPlatformScope() {
    return tenantId == 0L;
  }
}
