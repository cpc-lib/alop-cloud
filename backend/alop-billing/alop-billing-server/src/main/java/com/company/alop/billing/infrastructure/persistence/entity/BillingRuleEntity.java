package com.company.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BillingRuleEntity(
    long id,
    long tenantId,
    long agreementId,
    String chargeType,
    String calculationType,
    int cycleMonths,
    BigDecimal unitPrice,
    BigDecimal quantity,
    BigDecimal chargeableAreaSnapshot,
    int rateVersion,
    LocalDate startDate,
    LocalDate endDate,
    String status,
    int version) {}
