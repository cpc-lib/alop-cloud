package com.company.alop.organization.api.dto;

import java.time.Instant;

/**
 * Projection of an effective-dated {@code ownership_history} record.
 */
public record OwnershipHistoryDto(
    long id,
    long tenantId,
    String businessType,
    long businessId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant changedAt,
    Instant effectiveFrom,
    Instant effectiveTo) {
}
