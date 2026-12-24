package com.company.alop.ap.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Flat persistence entity matching the AP {@code payable} table. */
public record PayableEntity(
    long id,
    long tenantId,
    String payableNo,
    long supplierId,
    String sourceType,
    long sourceId,
    String currency,
    BigDecimal originalAmount,
    BigDecimal adjustmentAmount,
    BigDecimal payableAmount,
    BigDecimal paidAmount,
    BigDecimal outstandingAmount,
    LocalDate dueDate,
    String status,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
