package com.company.alop.ownersettlement.api.dto;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** DTO representing an OwnerStatement aggregating one or more batches for approval. */
public record OwnerStatementDto(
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
    OwnerSettlementStatus status,
    List<Long> batchIds,
    Long apPayableId,
    OwnerPayableStatus apPayableStatus,
    String decisionReason,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
