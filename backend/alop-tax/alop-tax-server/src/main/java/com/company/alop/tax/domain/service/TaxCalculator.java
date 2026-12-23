package com.company.alop.tax.domain.service;

import com.company.alop.tax.api.enums.AmountMode;
import com.company.alop.tax.api.enums.TaxMode;
import com.company.alop.tax.domain.taxrule.TaxRule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

public final class TaxCalculator {

  private TaxCalculator() {
  }

  public static TaxCalculation calculate(TaxRule rule, BigDecimal amount, String currency,
      AmountMode amountMode) {
    Objects.requireNonNull(rule, "rule must not be null");
    Objects.requireNonNull(amountMode, "amountMode must not be null");
    if (amount == null || amount.signum() <= 0) {
      throw new IllegalArgumentException("amount must be positive");
    }
    if (currency == null || currency.length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter code");
    }
    BigDecimal input = amount.setScale(2, RoundingMode.HALF_UP);
    BigDecimal net;
    BigDecimal tax;
    BigDecimal gross;
    if (rule.taxMode() == TaxMode.NON_TAXABLE) {
      net = input;
      tax = BigDecimal.ZERO.setScale(2);
      gross = input;
    } else if (rule.taxMode() == TaxMode.TAX_INCLUSIVE || amountMode == AmountMode.GROSS) {
      gross = input;
      net = gross.divide(BigDecimal.ONE.add(rule.taxRate()), 2, RoundingMode.HALF_UP);
      tax = gross.subtract(net).setScale(2, RoundingMode.HALF_UP);
    } else {
      net = input;
      tax = net.multiply(rule.taxRate()).setScale(2, RoundingMode.HALF_UP);
      gross = net.add(tax).setScale(2, RoundingMode.HALF_UP);
    }
    return new TaxCalculation(rule.taxMode(), rule.taxRate(), currency.toUpperCase(Locale.ROOT),
        net, tax, gross);
  }
}
