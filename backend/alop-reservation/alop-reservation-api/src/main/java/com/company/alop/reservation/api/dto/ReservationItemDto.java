package com.company.alop.reservation.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/** Immutable DTO representing a single requested or persisted reservation item. */
public record ReservationItemDto(
    long resourceUnitId,
    long offeringId,
    Instant startTime,
    Instant endTime,
    BigDecimal quotedPrice,
    Set<Long> conflictPeerResourceIds) {

  public ReservationItemDto {
    if (resourceUnitId <= 0 || offeringId <= 0) {
      throw new IllegalArgumentException("resourceUnitId and offeringId must be positive");
    }
    Objects.requireNonNull(startTime, "startTime must not be null");
    Objects.requireNonNull(endTime, "endTime must not be null");
    if (!endTime.isAfter(startTime)) {
      throw new IllegalArgumentException("endTime must be after startTime");
    }
    quotedPrice = quotedPrice == null ? BigDecimal.ZERO : quotedPrice;
    if (quotedPrice.signum() < 0) {
      throw new IllegalArgumentException("quotedPrice must not be negative");
    }
    conflictPeerResourceIds = conflictPeerResourceIds == null
        ? Set.of()
        : Set.copyOf(conflictPeerResourceIds);
  }
}
