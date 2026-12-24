package com.company.alop.ap.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

/** Flat persistence entity matching the AP {@code payment_request} table. */
public record PaymentRequestEntity(
    long id,
    long tenantId,
    String requestNo,
    long supplierId,
    String currency,
    BigDecimal requestedAmount,
    String status,
    String workflowInstanceId,
    int version,
    Instant createdAt,
    Instant updatedAt) {}
