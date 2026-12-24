package com.company.alop.asset.application.command;

import java.time.Instant;
import java.util.Objects;

public record ScheduleRenovationCommand(
    long tenantId,
    String renovationNo,
    long resourceUnitId,
    Instant startTime,
    Instant endTime,
    String reason) {
  public ScheduleRenovationCommand {
    if (tenantId <= 0 || resourceUnitId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (renovationNo == null || renovationNo.isBlank()) throw new IllegalArgumentException("renovationNo must not be blank");
    Objects.requireNonNull(startTime, "startTime must not be null");
    Objects.requireNonNull(endTime, "endTime must not be null");
    if (!endTime.isAfter(startTime)) throw new IllegalArgumentException("endTime must be after startTime");
    renovationNo = renovationNo.trim();
  }
}
