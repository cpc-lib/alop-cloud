package com.company.alop.reservation.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Persistence entity mapping the {@code reservation} table. */
public record ReservationEntity(
    long id,
    long tenantId,
    String reservationNo,
    long customerId,
    long quotationVersionId,
    LocalDateTime holdExpireAt,
    boolean depositRequired,
    BigDecimal depositAmount,
    BigDecimal depositPaidAmount,
    String status,
    Long convertedAgreementId,
    int version,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {
}
