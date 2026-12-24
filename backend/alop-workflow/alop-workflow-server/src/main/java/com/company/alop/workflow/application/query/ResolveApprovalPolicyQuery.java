package com.company.alop.workflow.application.query;

/** Query for resolving approver roles from an active tenant approval policy. */
public record ResolveApprovalPolicyQuery(
        long tenantId,
        String processKey,
        long businessId,
        String amountLevel,
        String discountLevel,
        String creditLevel) {

    public ResolveApprovalPolicyQuery {
        if (tenantId <= 0 || businessId <= 0) {
            throw new IllegalArgumentException("tenantId and businessId must be positive");
        }
        if (processKey == null || processKey.isBlank()) {
            throw new IllegalArgumentException("processKey must not be blank");
        }
        processKey = processKey.trim();
    }
}
