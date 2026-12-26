package cc.ivera.alop.invoice.application.query;

/** Query to fetch a single invoice within a tenant. */
public record GetInvoiceQuery(long tenantId, long invoiceId) {}
