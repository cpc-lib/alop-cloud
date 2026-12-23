package com.company.alop.billing.api.dto;

import com.company.alop.billing.api.enums.ChargeType;
import java.math.BigDecimal;

public record BillItemView(
    long id,
    long billId,
    ChargeType chargeType,
    BigDecimal quantity,
    BigDecimal unitPrice,
    BigDecimal originalAmount,
    BigDecimal discountAmount,
    BigDecimal finalAmount,
    long sourceRuleId,
    String calculationTrace,
    Long sourceMeterReadingId,
    Long sourceTariffPlanId,
    BigDecimal usageQuantity,
    String usageUnit) {}
