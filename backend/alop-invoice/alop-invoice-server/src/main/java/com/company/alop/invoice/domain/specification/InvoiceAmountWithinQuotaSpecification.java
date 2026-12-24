package com.company.alop.invoice.domain.specification;

import com.company.alop.invoice.domain.quota.InvoiceQuotaCheck;
import java.math.BigDecimal;

/** Specification checking that an invoice amount does not exceed reserved quota. */
public final class InvoiceAmountWithinQuotaSpecification {

  public boolean isSatisfiedBy(BigDecimal reservedQuota, BigDecimal invoiceAmount) {
    return new InvoiceQuotaCheck(reservedQuota, invoiceAmount).isWithinQuota();
  }
}
