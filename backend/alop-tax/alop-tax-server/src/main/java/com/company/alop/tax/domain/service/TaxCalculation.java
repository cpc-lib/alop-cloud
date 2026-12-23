package com.company.alop.tax.domain.service;

import com.company.alop.tax.api.enums.TaxMode;
import java.math.BigDecimal;

public record TaxCalculation(TaxMode taxMode, BigDecimal taxRate, String currency,
    BigDecimal netAmount, BigDecimal taxAmount, BigDecimal grossAmount) {
}
