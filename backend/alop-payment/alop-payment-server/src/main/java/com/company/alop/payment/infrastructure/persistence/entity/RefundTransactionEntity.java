package com.company.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record RefundTransactionEntity(
    long id,
    long tenantId,
    long refundOrderId,
    String providerRefundNo,
    BigDecimal amount,
    String status,
    LocalDateTime occurredAt) {}
