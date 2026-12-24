package com.company.alop.asset.application.query;

import java.time.Instant;
import java.util.Objects;

public record GetAvailabilityQuery(long tenantId, long resourceUnitId, Instant startTime, Instant endTime) {
  public GetAvailabilityQuery {
    if (tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("tenantId and resourceUnitId must be positive");
    }
    Objects.requireNonNull(startTime, "startTime must not be null");
    Objects.requireNonNull(endTime, "endTime must not be null");
    if (!endTime.isAfter(startTime)) {
      throw new IllegalArgumentException("endTime must be after startTime");
    }
  }
}
