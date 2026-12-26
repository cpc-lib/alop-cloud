package cc.ivera.alop.ownersettlement.api.dto;

import cc.ivera.alop.ownersettlement.api.enums.OwnerStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerType;
import java.time.Instant;

/** DTO representing a PropertyOwner master record. */
public record PropertyOwnerDto(
    long id,
    long tenantId,
    String ownerNo,
    OwnerType ownerType,
    String ownerName,
    String taxNo,
    OwnerStatus status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
