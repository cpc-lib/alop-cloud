package com.company.alop.tax.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring the {@code tax_category} table.
 */
public record TaxCategoryEntity(
    long id,
    long tenantId,
    String categoryCode,
    String categoryName,
    String status,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {
}
