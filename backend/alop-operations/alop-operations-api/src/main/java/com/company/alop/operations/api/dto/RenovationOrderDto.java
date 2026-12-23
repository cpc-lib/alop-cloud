package com.company.alop.operations.api.dto;

import com.company.alop.operations.api.enums.RenovationStatus;
import java.time.Instant;

/** Published read model for a renovation order. */
public record RenovationOrderDto(
    long id,
    long tenantId,
    String renovationNo,
    long resourceUnitId,
    Instant startTime,
    Instant endTime,
    RenovationStatus status,
    String reason,
    int version) {}
