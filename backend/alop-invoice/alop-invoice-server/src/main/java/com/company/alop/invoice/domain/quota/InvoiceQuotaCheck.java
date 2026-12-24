package com.company.alop.invoice.domain.quota;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Value object enforcing the V7.0 invariant: invoice amount &lt;= reserved quota. */
public record InvoiceQuotaCheck(BigDecimal reservedQuota, BigDecimal invoiceAmount) {

  public static final ErrorDefinition QUOTA_EXCEEDED =
      new ErrorDefinition("INVOICE_QUOTA_EXCEEDED", 422, false,
          "开票金额超过已预留可开票额度");

  public InvoiceQuotaCheck {
    if (reservedQuota == null || reservedQuota.signum() < 0) {
      throw new IllegalArgumentException("reservedQuota must be non-negative");
    }
    if (invoiceAmount == null || invoiceAmount.signum() <= 0) {
      throw new IllegalArgumentException("invoiceAmount must be positive");
    }
    reservedQuota = reservedQuota.setScale(2, RoundingMode.HALF_UP);
    invoiceAmount = invoiceAmount.setScale(2, RoundingMode.HALF_UP);
  }

  public boolean isWithinQuota() {
    return invoiceAmount.compareTo(reservedQuota) <= 0;
  }

  public void requireWithinQuota() {
    if (!isWithinQuota()) {
      throw new BusinessException(QUOTA_EXCEEDED);
    }
  }
}
