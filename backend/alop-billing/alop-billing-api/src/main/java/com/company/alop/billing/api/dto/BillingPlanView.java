package com.company.alop.billing.api.dto;

import com.company.alop.billing.api.enums.BillingPlanStatus;

public record BillingPlanView(
    long id, long tenantId, long agreementId, int planVersion, BillingPlanStatus status, int itemCount) {}
