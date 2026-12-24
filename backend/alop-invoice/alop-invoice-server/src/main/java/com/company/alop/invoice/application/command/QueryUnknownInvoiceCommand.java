package com.company.alop.invoice.application.command;

/** Command to query an UNKNOWN invoice issuance against the provider (never blindly retried). */
public record QueryUnknownInvoiceCommand(
    long tenantId,
    long applicationId,
    String providerRequestNo,
    int expectedVersion) {}
