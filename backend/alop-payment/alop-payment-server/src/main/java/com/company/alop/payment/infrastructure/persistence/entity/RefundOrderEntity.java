package com.company.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;

public record RefundOrderEntity(
    long id,
    long tenantId,
    String refundNo,
    long paymentOrderId,
    long originalTransactionId,
    BigDecimal refundAmount,
    String reason,
    String status,
    String providerRefundNo,
    int version) {}
