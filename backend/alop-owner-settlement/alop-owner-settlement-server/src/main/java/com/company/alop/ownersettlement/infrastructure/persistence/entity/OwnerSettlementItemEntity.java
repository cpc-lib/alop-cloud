package com.company.alop.ownersettlement.infrastructure.persistence.entity;

import java.math.BigDecimal;

public record OwnerSettlementItemEntity(
    long id,
    long tenantId,
    long batchId,
    String sourceType,
    String sourceId,
    String category,
    BigDecimal grossAmount,
    BigDecimal deductionAmount,
    BigDecimal settlementAmount,
    String calculationTraceJson) {}
