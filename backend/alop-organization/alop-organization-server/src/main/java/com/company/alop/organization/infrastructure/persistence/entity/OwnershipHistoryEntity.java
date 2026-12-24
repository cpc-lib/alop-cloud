package com.company.alop.organization.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring table {@code ownership_history}.
 */
public record OwnershipHistoryEntity(
    long id,
    long tenantId,
    String businessType,
    long businessId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    LocalDateTime changedAt,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo) {
}
