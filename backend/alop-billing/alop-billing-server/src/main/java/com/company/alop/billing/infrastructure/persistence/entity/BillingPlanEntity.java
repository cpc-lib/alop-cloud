package com.company.alop.billing.infrastructure.persistence.entity;

import java.time.LocalDateTime;

public record BillingPlanEntity(
    long id,
    long tenantId,
    long agreementId,
    int planVersion,
    String status,
    LocalDateTime generatedAt) {}
