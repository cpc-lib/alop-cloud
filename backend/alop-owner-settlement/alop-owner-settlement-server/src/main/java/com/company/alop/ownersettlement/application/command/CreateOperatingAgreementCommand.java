package com.company.alop.ownersettlement.application.command;

import java.time.LocalDate;

public record CreateOperatingAgreementCommand(
    long tenantId,
    long ownerId,
    long assetId,
    String agreementNo,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    String idempotencyKey) {}
