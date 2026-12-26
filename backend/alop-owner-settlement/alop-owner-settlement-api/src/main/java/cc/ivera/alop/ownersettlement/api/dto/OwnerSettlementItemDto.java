package cc.ivera.alop.ownersettlement.api.dto;

import cc.ivera.alop.ownersettlement.api.enums.SettlementLineCategory;
import cc.ivera.alop.ownersettlement.api.enums.SettlementSourceType;
import java.math.BigDecimal;

/** DTO representing a single calculated OwnerSettlementItem line. */
public record OwnerSettlementItemDto(
    long id,
    long tenantId,
    long batchId,
    SettlementSourceType sourceType,
    String sourceId,
    SettlementLineCategory category,
    BigDecimal grossAmount,
    BigDecimal deductionAmount,
    BigDecimal settlementAmount,
    String calculationTraceJson) {}
