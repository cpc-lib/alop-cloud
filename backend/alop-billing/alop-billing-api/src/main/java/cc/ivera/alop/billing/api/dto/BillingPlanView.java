package cc.ivera.alop.billing.api.dto;

import cc.ivera.alop.billing.api.enums.BillingPlanStatus;

public record BillingPlanView(
    long id, long tenantId, long agreementId, int planVersion, BillingPlanStatus status, int itemCount) {}
