package com.company.alop.billing.domain.tariff;

import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;

public record TariffTier(String tierCode, BigDecimal upperBound, BigDecimal unitPrice) {
  public TariffTier {
    if (tierCode == null || tierCode.isBlank() || unitPrice == null || unitPrice.signum() < 0
        || (upperBound != null && upperBound.signum() <= 0)) {
      throw new BillingDomainException("UTILITY_TARIFF_TIER_INVALID", "Tariff tier is invalid");
    }
  }
}
