package com.company.alop.reservation.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mapping the {@code resource_occupancy} table. */
public record ResourceOccupancyEntity(
    long id,
    long tenantId,
    long resourceUnitId,
    String occupancyType,
    LocalDateTime startTime,
    LocalDateTime endTime,
    String sourceType,
    long sourceId,
    String status,
    int version) {
}
