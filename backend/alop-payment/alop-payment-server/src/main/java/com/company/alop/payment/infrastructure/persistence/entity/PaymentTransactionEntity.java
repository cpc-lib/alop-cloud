package com.company.alop.payment.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PaymentTransactionEntity(
    long id,
    long tenantId,
    long paymentOrderId,
    String channel,
    String channelTradeNo,
    String transactionType,
    BigDecimal amount,
    String currency,
    String status,
    LocalDateTime occurredAt,
    String rawPayloadHash) {}
