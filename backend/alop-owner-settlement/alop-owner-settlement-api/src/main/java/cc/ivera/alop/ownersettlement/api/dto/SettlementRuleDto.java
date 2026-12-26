package cc.ivera.alop.ownersettlement.api.dto;

import cc.ivera.alop.ownersettlement.api.enums.SettlementRuleStatus;
import cc.ivera.alop.ownersettlement.api.enums.SettlementRuleType;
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
