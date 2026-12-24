package com.company.alop.ownersettlement.infrastructure.persistence.entity;

import java.time.LocalDate;

public record SettlementRuleEntity(
    long id,
    long tenantId,
    long ownerOperatingAgreementId,
    String ruleType,
    String ruleJson,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    int versionNo,
    String status) {}
