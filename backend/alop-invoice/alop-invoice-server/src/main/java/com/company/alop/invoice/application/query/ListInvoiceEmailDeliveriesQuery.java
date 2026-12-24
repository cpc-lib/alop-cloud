package com.company.alop.invoice.application.query;

/** Query to list email delivery instruction history for an invoice. */
public record ListInvoiceEmailDeliveriesQuery(long tenantId, long invoiceId) {}
