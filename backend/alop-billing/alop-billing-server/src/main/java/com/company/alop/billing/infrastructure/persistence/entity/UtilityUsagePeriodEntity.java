package com.company.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record UtilityUsagePeriodEntity(
    long id,
    long tenantId,
    long agreementId,
    Long agreementItemId,
    long resourceUnitId,
    long meterId,
    String utilityType,
    LocalDateTime periodStart,
    LocalDateTime periodEnd,
    long startReadingId,
    long endReadingId,
    BigDecimal startValue,
    BigDecimal endValue,
    BigDecimal meterMultiplier,
    BigDecimal allocationFactor,
    long tariffPlanId,
    int tariffVersion,
    String calculationTraceJson,
    String status) {}
