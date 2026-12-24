package com.company.alop.invoice.application.command;

/** Command to request a red-flush against an issued invoice. */
public record RequestRedFlushCommand(
    long tenantId,
    long originalInvoiceId,
    int expectedVersion,
    String redInvoiceNo,
    String reason,
    long operatorId) {}
