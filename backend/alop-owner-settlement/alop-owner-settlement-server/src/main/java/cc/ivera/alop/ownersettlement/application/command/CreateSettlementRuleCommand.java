package cc.ivera.alop.ownersettlement.application.command;

import cc.ivera.alop.ownersettlement.api.enums.SettlementRuleType;
import cc.ivera.alop.ownersettlement.domain.settlementrule.SettlementRuleSpec;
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
