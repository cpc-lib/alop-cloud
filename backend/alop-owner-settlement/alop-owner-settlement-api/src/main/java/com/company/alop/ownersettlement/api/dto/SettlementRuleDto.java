package com.company.alop.ownersettlement.api.dto;

import com.company.alop.ownersettlement.api.enums.SettlementRuleStatus;
import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import java.time.LocalDate;

/** DTO representing a versioned SettlementRule attached to an operating agreement. */
public record SettlementRuleDto(
    long id,
    long tenantId,
    long ownerOperatingAgreementId,
    SettlementRuleType ruleType,
    String ruleJson,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    int versionNo,
    SettlementRuleStatus status) {}
