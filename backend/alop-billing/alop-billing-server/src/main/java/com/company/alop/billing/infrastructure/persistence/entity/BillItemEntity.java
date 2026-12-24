package com.company.alop.billing.infrastructure.persistence.entity;

import java.math.BigDecimal;

public record BillItemEntity(
    long id,
    long tenantId,
    long billId,
    String chargeType,
    String description,
    BigDecimal quantity,
    BigDecimal unitPrice,
    BigDecimal originalAmount,
    BigDecimal discountAmount,
    BigDecimal finalAmount,
    long sourceRuleId,
    String calculationTrace) {}
