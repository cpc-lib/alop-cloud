package cc.ivera.alop.invoice.domain.specification;

import cc.ivera.alop.invoice.api.enums.InvoiceStatus;
import cc.ivera.alop.invoice.domain.invoice.Invoice;

/** Specification checking whether an invoice is eligible for red-flush under the caller tenant. */
public final class RedFlushEligibilitySpecification {

  public boolean isSatisfiedBy(long tenantId, Invoice invoice) {
    return invoice != null
        && invoice.tenantId() == tenantId
        && invoice.status() == InvoiceStatus.ISSUED;
  }
}
