package com.company.alop.operations.api.dto;

import com.company.alop.operations.api.enums.MaintenanceStatus;
import java.time.Instant;

/** Published read model for a maintenance order. */
public record MaintenanceOrderDto(
    long id,
    long tenantId,
    String maintenanceNo,
    long resourceUnitId,
    boolean emergency,
    Instant plannedStart,
    Instant plannedEnd,
    MaintenanceStatus status,
    String problem,
    int version) {}
