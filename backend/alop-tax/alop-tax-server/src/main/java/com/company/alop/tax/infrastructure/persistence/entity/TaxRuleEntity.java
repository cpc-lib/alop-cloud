package com.company.alop.tax.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Persistence entity mirroring the {@code tax_rule} table.
 */
public record TaxRuleEntity(
    long id,
    long tenantId,
    String jurisdictionCode,
    String taxCategoryCode,
    String taxMode,
    BigDecimal taxRate,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo,
    int versionNo,
    String status,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {
}
