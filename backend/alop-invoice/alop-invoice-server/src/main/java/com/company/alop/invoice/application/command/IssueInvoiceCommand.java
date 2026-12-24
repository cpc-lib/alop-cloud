package com.company.alop.invoice.application.command;

import java.math.BigDecimal;

/** Command to issue an approved invoice via external tax provider. */
public record IssueInvoiceCommand(
    long tenantId,
    long applicationId,
    int expectedAppVersion,
    String providerRequestNo,
    String invoiceNo,
    String provider,
    String invoiceType,
    BigDecimal amount,
    BigDecimal taxAmount,
    long operatorId) {}
