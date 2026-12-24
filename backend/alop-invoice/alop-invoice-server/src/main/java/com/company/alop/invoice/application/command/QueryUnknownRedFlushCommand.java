package com.company.alop.invoice.application.command;

/** Command to query an UNKNOWN red-flush application against the provider. */
public record QueryUnknownRedFlushCommand(
    long tenantId,
    long redFlushApplicationId,
    String providerRequestNo) {}
