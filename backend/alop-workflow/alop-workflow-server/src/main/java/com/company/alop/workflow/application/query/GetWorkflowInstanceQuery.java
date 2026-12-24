package com.company.alop.workflow.application.query;

/** Query to retrieve a tenant-scoped workflow process instance link by business key. */
public record GetWorkflowInstanceQuery(
        long tenantId,
        String businessType,
        long businessId) {

    public GetWorkflowInstanceQuery {
        if (tenantId <= 0 || businessId <= 0) {
            throw new IllegalArgumentException("tenantId and businessId must be positive");
        }
        if (businessType == null || businessType.isBlank()) {
            throw new IllegalArgumentException("businessType must not be blank");
        }
        businessType = businessType.trim();
    }
}
