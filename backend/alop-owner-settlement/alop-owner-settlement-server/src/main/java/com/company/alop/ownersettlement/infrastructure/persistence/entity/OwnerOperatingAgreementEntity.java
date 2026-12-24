package com.company.alop.ownersettlement.infrastructure.persistence.entity;

import java.time.Instant;
import java.time.LocalDate;

public record OwnerOperatingAgreementEntity(
    long id,
    long tenantId,
    long ownerId,
    long assetId,
    String agreementNo,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    String status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
