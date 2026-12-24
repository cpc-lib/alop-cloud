package com.company.alop.invoice.api.dto;

import com.company.alop.invoice.api.enums.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** Summary projection of an invoice application. */
public record InvoiceApplicationSummaryDto(
    long applicationId,
    long tenantId,
    String applicationNo,
    long customerId,
    String invoiceType,
    String title,
    BigDecimal requestedAmount,
    InvoiceStatus status,
    String providerRequestNo,
    Instant submittedAt,
    int version) {}
