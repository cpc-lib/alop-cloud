package com.company.alop.payment.api.event;

import com.company.alop.payment.api.enums.PaymentChannel;
import java.time.Instant;

public record PaymentUnknownEvent(
    long paymentOrderId, String paymentNo, long attemptId, String attemptNo,
    PaymentChannel channel, Instant unknownSince, String reasonCode, int queryCount) {}
