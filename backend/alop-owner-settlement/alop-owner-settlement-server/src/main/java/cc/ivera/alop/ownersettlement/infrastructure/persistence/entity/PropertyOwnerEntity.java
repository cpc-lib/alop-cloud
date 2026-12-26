package cc.ivera.alop.ownersettlement.infrastructure.persistence.entity;

import java.time.Instant;

public record PropertyOwnerEntity(
    long id,
    long tenantId,
    String ownerNo,
    String ownerType,
    String ownerName,
    String taxNo,
    String status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
