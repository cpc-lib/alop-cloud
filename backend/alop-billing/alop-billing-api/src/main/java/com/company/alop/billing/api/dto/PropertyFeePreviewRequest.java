package com.company.alop.billing.api.dto;

import com.company.alop.billing.api.enums.CalculationType;
import java.math.BigDecimal;
import java.time.LocalDate;

public record PropertyFeePreviewRequest(
    CalculationType calculationType,
    BigDecimal chargeableAreaSnapshot,
    BigDecimal unitPrice,
    BigDecimal fixedAmount,
    BigDecimal rentAmount,
    BigDecimal percentage,
    LocalDate periodStart,
    LocalDate periodEnd) {}
