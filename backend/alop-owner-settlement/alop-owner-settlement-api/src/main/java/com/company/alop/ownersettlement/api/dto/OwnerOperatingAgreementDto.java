package com.company.alop.ownersettlement.api.dto;

import com.company.alop.ownersettlement.api.enums.AgreementStatus;
import java.time.Instant;
import java.time.LocalDate;

/** DTO representing an OwnerOperatingAgreement binding an owner and an asset. */
public record OwnerOperatingAgreementDto(
    long id,
    long tenantId,
    long ownerId,
    long assetId,
    String agreementNo,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    AgreementStatus status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
