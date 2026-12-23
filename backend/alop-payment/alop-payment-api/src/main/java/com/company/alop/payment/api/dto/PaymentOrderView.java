package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.PaymentOrderStatus;
import java.time.Instant;
import java.util.List;

public record PaymentOrderView(
    String paymentNo, long customerId, Money amount, PaymentOrderStatus status,
    String processingState, Instant expireAt, Instant paidAt,
    Money refundableAmount, PaymentAttemptView activeAttempt,
    List<PaymentBusinessTarget> businessRelations) {}
