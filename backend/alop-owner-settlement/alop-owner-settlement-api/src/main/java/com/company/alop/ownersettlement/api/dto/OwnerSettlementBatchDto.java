package com.company.alop.ownersettlement.api.dto;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.SettlementBatchType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** DTO representing an OwnerSettlementBatch with optional calculated items. */
public record OwnerSettlementBatchDto(
    long id,
    long tenantId,
    String batchNo,
    long ownerId,
    SettlementBatchType batchType,
    Long originalBatchId,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal grossEligibleAmount,
    BigDecimal deductionAmount,
    BigDecimal payableAmount,
    String currency,
    OwnerSettlementStatus status,
    int version,
    Instant createdAt,
    Instant updatedAt,
    List<OwnerSettlementItemDto> items) {}
