package com.company.alop.payment.infrastructure.persistence.entity;

import java.time.LocalDateTime;

public record PaymentAttemptEntity(
    long id,
    long tenantId,
    String attemptNo,
    long paymentOrderId,
    String channel,
    String paymentMethod,
    long merchantConfigId,
    String providerRequestNo,
    String status,
    LocalDateTime expireAt,
    int version,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {}
