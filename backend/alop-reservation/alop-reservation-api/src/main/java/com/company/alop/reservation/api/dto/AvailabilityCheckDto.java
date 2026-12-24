package com.company.alop.reservation.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable result DTO for resource availability queries over a [startTime, endTime) slot. */
public record AvailabilityCheckDto(
    long tenantId,
    long resourceUnitId,
    Instant startTime,
    Instant endTime,
    boolean available,
    List<Long> conflictingResourceUnitIds,
    String reason) {

  public AvailabilityCheckDto {
    if (tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("tenantId and resourceUnitId must be positive");
    }
    Objects.requireNonNull(startTime, "startTime must not be null");
    Objects.requireNonNull(endTime, "endTime must not be null");
    if (!endTime.isAfter(startTime)) {
      throw new IllegalArgumentException("endTime must be after startTime");
    }
    conflictingResourceUnitIds = List.copyOf(
        conflictingResourceUnitIds == null ? List.of() : conflictingResourceUnitIds);
  }
}
