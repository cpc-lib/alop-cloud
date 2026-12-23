package com.company.alop.payment.api.event;

import java.time.Instant;

public record PaymentClosedEvent(long paymentOrderId, String paymentNo, Instant closedAt, String reasonCode) {}
