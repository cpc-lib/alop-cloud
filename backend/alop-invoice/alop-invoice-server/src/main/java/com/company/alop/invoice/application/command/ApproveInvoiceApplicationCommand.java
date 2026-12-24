package com.company.alop.invoice.application.command;

/** Command to approve a submitted invoice application. */
public record ApproveInvoiceApplicationCommand(
    long tenantId,
    long applicationId,
    int expectedVersion,
    long approverId) {}
