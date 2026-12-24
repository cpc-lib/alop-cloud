package com.company.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;

public record PaymentBusinessRelationEntity(
    long id,
    long tenantId,
    long paymentOrderId,
    String businessType,
    long businessId,
    BigDecimal expectedAmount) {}
