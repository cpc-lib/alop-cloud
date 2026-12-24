package com.company.alop.invoice.application.query;

/** Query to list invoice applications within a tenant. */
public record ListInvoiceApplicationsQuery(long tenantId, Long customerId, String status, int limit) {}
