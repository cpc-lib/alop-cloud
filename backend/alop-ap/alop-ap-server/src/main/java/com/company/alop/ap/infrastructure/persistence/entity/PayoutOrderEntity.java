package com.company.alop.ap.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

/** Flat persistence entity capturing AP payout order execution state. */
public record PayoutOrderEntity(
    String payoutNo,
    long requestId,
    String channel,
    String providerRequestNo,
    String providerStatus,
    BigDecimal amount,
    String currency,
    String status,
    Instant unknownSince,
    Instant lastQueryAt,
    int queryCount,
    int version,
    boolean reservationHeld,
    boolean lateSuccess) {}
