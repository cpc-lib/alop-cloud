package com.company.alop.ownersettlement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record OwnerStatementEntity(
    long id,
    long tenantId,
    String statementNo,
    long ownerId,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal totalGrossAmount,
    BigDecimal totalDeductionAmount,
    BigDecimal totalPayableAmount,
    String currency,
    List<Long> batchIds,
    String status,
    Long apPayableId,
    String apPayableStatus,
    Instant apConfirmedAt,
    String decisionReason,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
