package com.company.alop.reservation.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Persistence entity mapping the {@code reservation_item} table. */
public record ReservationItemEntity(
    long id,
    long tenantId,
    long reservationId,
    long resourceUnitId,
    long offeringId,
    LocalDateTime startTime,
    LocalDateTime endTime,
    BigDecimal quotedPrice) {
}
