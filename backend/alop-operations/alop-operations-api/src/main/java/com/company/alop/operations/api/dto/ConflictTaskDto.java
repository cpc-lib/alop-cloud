package com.company.alop.operations.api.dto;

import com.company.alop.operations.api.enums.ConflictTaskStatus;
import java.time.Instant;

/** Published read model for a resource schedule conflict task. */
public record ConflictTaskDto(
    long id,
    long tenantId,
    String taskNo,
    long resourceUnitId,
    String sourceType,
    long sourceId,
    Instant conflictStart,
    Instant conflictEnd,
    ConflictTaskStatus status,
    String resolution,
    int version) {}
