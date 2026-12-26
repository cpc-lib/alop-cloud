package cc.ivera.alop.payment.api.dto;

import cc.ivera.alop.payment.api.enums.RefundOrderStatus;
import java.time.Instant;

public record RefundOrderView(
    String refundNo, String paymentNo, Money refundAmount, RefundOrderStatus status,
    String refundReservationId, String providerRefundNo, Instant unknownSince, Instant succeededAt) {}
