package com.company.alop.invoice.api.dto;

import java.time.Instant;

/** Summary projection of a red-flush application. */
public record RedFlushSummaryDto(
    long redFlushApplicationId,
    long tenantId,
    long originalInvoiceId,
    Long redInvoiceId,
    String redInvoiceNo,
    String providerRequestNo,
    String status,
    String reason,
    Instant requestedAt,
    int version) {}
