package com.company.alop.reservation.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mapping the {@code resource_schedule_guard} table. */
public record ResourceScheduleGuardEntity(
    long tenantId,
    long resourceUnitId,
    long scheduleVersion,
    LocalDateTime updatedAt) {
}
