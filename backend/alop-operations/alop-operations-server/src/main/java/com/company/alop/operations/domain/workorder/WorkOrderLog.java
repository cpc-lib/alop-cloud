package com.company.alop.operations.domain.workorder;

import java.time.Instant;

/** Append-only audit log line for a work-order transition. */
public record WorkOrderLog(
    long id,
    long tenantId,
    long workOrderId,
    String action,
    String fromStatus,
    String toStatus,
    Long operatorId,
    String remark,
    Instant occurredAt) {}
