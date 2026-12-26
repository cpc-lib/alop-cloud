package cc.ivera.alop.crm.domain.assignment;

import java.time.Instant;

/** Ownership change audit entry for a customer. */
public record OwnershipHistory(
    long id,
    long tenantId,
    long customerId,
    Long oldOwnerId,
    Long newOwnerId,
    String reason,
    long changedBy,
    Instant changedAt) {}
