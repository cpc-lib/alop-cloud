package com.company.alop.crm.domain.opportunity;

import java.time.Instant;

/** Stage transition audit entry with duration. */
public record OpportunityStageHistory(
    long id,
    long tenantId,
    long opportunityId,
    String fromStage,
    String toStage,
    long changedBy,
    Instant changedAt,
    Long durationSeconds,
    String reason) {}
