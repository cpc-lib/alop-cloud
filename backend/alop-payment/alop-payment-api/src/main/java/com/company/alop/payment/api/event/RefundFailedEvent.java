package com.company.alop.payment.api.event;

import java.math.BigDecimal;
import java.time.Instant;

public record RefundFailedEvent(
    long refundId, String refundNo, long paymentOrderId, String paymentNo,
    String refundReservationId, BigDecimal refundAmount, String currency,
    String reasonCode, Instant failedAt) {}
