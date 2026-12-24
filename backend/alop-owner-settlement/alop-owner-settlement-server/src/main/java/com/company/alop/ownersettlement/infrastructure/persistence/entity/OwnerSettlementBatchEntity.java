package com.company.alop.ownersettlement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record OwnerSettlementBatchEntity(
    long id,
    long tenantId,
    String batchNo,
    long ownerId,
    String batchType,
    Long originalBatchId,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal grossEligibleAmount,
    BigDecimal deductionAmount,
    BigDecimal payableAmount,
    String currency,
    String status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
