package com.company.alop.asset.application.saga;

import java.time.Instant;
import java.util.Objects;

public record ResourceSaleSagaState(
    String sagaId,
    long tenantId,
    long resourceUnitId,
    String listingNo,
    int expectedVersion,
    ResourceSaleSagaStatus status,
    String reason,
    Instant updatedAt) {
  public ResourceSaleSagaState {
    if (sagaId == null || sagaId.isBlank()) throw new IllegalArgumentException("sagaId must not be blank");
    if (tenantId <= 0 || resourceUnitId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (listingNo == null || listingNo.isBlank()) throw new IllegalArgumentException("listingNo must not be blank");
    if (expectedVersion < 0) throw new IllegalArgumentException("expectedVersion must not be negative");
    Objects.requireNonNull(status, "status must not be null");
    Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }
}
