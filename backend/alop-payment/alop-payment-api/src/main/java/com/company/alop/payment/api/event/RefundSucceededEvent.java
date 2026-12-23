package com.company.alop.payment.api.event;

import java.math.BigDecimal;
import java.time.Instant;

public record RefundSucceededEvent(
    long refundId, String refundNo, long paymentOrderId, String paymentNo,
    long originalTransactionId, long refundTransactionId, String refundReservationId,
    String channel, String providerRefundNo, BigDecimal refundAmount, String currency,
    Instant succeededAt) {}
