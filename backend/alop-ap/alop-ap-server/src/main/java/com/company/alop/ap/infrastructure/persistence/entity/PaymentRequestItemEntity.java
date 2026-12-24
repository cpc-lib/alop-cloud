package com.company.alop.ap.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** Flat persistence entity matching the AP {@code payment_request_item} table. */
public record PaymentRequestItemEntity(
    long id,
    long tenantId,
    long paymentRequestId,
    long payableId,
    BigDecimal amount) {}
