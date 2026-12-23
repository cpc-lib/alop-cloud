package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.RefundOrderStatus;
import java.time.Instant;

public record RefundOrderView(
    String refundNo, String paymentNo, Money refundAmount, RefundOrderStatus status,
    String refundReservationId, String providerRefundNo, Instant unknownSince, Instant succeededAt) {}
