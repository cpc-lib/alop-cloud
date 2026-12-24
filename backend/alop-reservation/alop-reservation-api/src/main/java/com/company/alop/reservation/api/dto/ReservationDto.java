package com.company.alop.reservation.api.dto;

import com.company.alop.reservation.api.enums.ReservationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable DTO representing a reservation aggregate snapshot for cross-service transport. */
public record ReservationDto(
    long reservationId,
    long tenantId,
    String reservationNo,
    long customerId,
    long quotationVersionId,
    Instant holdExpireAt,
    ReservationStatus status,
    Long convertedAgreementId,
    int version,
    List<ReservationItemDto> items,
    Instant createdAt,
    Instant updatedAt) {

  public ReservationDto {
    if (reservationId <= 0 || tenantId <= 0 || customerId <= 0 || quotationVersionId <= 0) {
      throw new IllegalArgumentException("reservation identifiers must be positive");
    }
    if (reservationNo == null || reservationNo.isBlank()) {
      throw new IllegalArgumentException("reservationNo must not be blank");
    }
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    Objects.requireNonNull(status, "status must not be null");
    items = List.copyOf(items == null ? List.of() : items);
  }
}
