package cc.ivera.alop.ownersettlement.api.dto;

import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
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
