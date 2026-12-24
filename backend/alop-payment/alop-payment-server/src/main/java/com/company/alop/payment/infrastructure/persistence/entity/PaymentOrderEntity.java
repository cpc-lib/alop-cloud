package com.company.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PaymentOrderEntity(
    long id,
    long tenantId,
    String paymentNo,
    long customerId,
    String channel,
    String currency,
    BigDecimal amount,
    String status,
    LocalDateTime expireAt,
    String idempotencyKey,
    int version,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {}
