package com.company.alop.organization.application.command;

import com.company.alop.organization.api.enums.OwnershipBusinessType;
import java.time.Instant;

/**
 * Command matching V7.0 SPEC {@code TransferOwnership}.
 */
public record TransferOwnershipCommand(
    long tenantId,
    OwnershipBusinessType businessType,
    long businessId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant effectiveFrom,
    Instant effectiveTo) {
}
