package com.company.alop.tax.infrastructure.persistence.converter;

import com.company.alop.tax.domain.taxcategory.TaxCategory;
import com.company.alop.tax.infrastructure.persistence.entity.TaxCategoryEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Converts between {@link TaxCategory} aggregates and {@link TaxCategoryEntity} records.
 */
public final class TaxCategoryPersistenceConverter {

  private TaxCategoryPersistenceConverter() {
  }

  public static TaxCategoryEntity toEntity(TaxCategory category, Instant now) {
    Objects.requireNonNull(category, "category must not be null");
    LocalDateTime ts = LocalDateTime.ofInstant(Objects.requireNonNull(now, "now must not be null"), ZoneOffset.UTC);
    return new TaxCategoryEntity(
        category.id(),
        category.tenantId(),
        category.categoryCode(),
        category.categoryName(),
        category.active() ? "ACTIVE" : "INACTIVE",
        ts,
        ts);
  }

  public static TaxCategory toDomain(TaxCategoryEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    TaxCategory category = TaxCategory.active(
        entity.id(),
        entity.tenantId(),
        entity.categoryCode(),
        entity.categoryName());
    if (!"ACTIVE".equalsIgnoreCase(entity.status())) {
      category.deactivate();
    }
    return category;
  }
}
