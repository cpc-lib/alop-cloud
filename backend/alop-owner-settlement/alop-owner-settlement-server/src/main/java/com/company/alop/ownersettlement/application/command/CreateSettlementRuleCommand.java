package com.company.alop.ownersettlement.application.command;

import com.company.alop.ownersettlement.api.enums.SettlementRuleType;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
import java.time.LocalDate;

public record CreateSettlementRuleCommand(
    long tenantId,
    long agreementId,
    SettlementRuleType ruleType,
    String ruleJson,
    SettlementRuleSpec spec,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    int versionNo) {}
