package cc.ivera.alop.invoice.application.service;

import java.math.BigDecimal;

/**
 * Port bridging {@code alop-invoice} to {@code alop-finance} invoice quota reservation
 * ({@code invoice_quota_reservation}) so duplicate or over-quota invoice applications on the
 * same {@code payment_allocation} are synchronously blocked with {@code 409 INVOICE_QUOTA_EXCEEDED}.
 */
public interface InvoiceQuotaReservationPort {

  void reserveQuota(long tenantId, long invoiceApplicationId, long allocationId, BigDecimal amount);

  default void releaseQuotaBestEffort(long tenantId, long invoiceApplicationId) {}

  static InvoiceQuotaReservationPort noop() {
    return (tenantId, invoiceApplicationId, allocationId, amount) -> {};
  }
}
