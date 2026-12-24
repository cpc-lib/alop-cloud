package com.company.alop.billing.infrastructure.persistence.entity;

import java.time.LocalDateTime;

public record UtilityTariffPlanEntity(
    long id,
    long tenantId,
    String tariffCode,
    String utilityType,
    String pricingMode,
    String currency,
    String unitCode,
    int versionNo,
    LocalDateTime effectiveFrom,
    LocalDateTime effectiveTo,
    String status) {}
