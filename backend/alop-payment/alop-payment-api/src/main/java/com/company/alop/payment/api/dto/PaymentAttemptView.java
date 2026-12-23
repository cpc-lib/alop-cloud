package com.company.alop.payment.api.dto;

import com.company.alop.payment.api.enums.PaymentAttemptStatus;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import java.time.Instant;
import java.util.Map;

public record PaymentAttemptView(
    String attemptNo, PaymentChannel channel, PaymentMethod paymentMethod,
    PaymentAttemptStatus status, Instant expireAt, Map<String, Object> clientAction) {}
