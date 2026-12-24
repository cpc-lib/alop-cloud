package com.company.alop.invoice.api.dto;

import com.company.alop.invoice.api.enums.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** Summary projection of an issued or lifecycle-tracked invoice. */
public record InvoiceSummaryDto(
    long invoiceId,
    long tenantId,
    String invoiceNo,
    long applicationId,
    String invoiceType,
    InvoiceStatus status,
    BigDecimal amount,
    BigDecimal taxAmount,
    String provider,
    Long pdfFileId,
    Long ofdFileId,
    Instant issuedAt,
    int version) {}
