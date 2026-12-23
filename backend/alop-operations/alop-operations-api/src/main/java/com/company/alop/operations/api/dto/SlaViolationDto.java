package com.company.alop.operations.api.dto;

import java.time.Instant;

/** Published SLA violation fact for notification triggers. */
public record SlaViolationDto(
    long workOrderId,
    long tenantId,
    String workOrderType,
    Long assigneeUserId,
    String slaType,
    String triggerKey,
    Instant detectedAt) {}
