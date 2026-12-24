package com.company.alop.workflow.application.query;

/** Query for listing pending approval tasks within a tenant, with optional filters. */
public record ListPendingTasksQuery(
        long tenantId,
        String assigneeRole,
        Long assigneeId,
        String processKey,
        String businessType,
        Long businessId) {

    public ListPendingTasksQuery {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
    }

    public static ListPendingTasksQuery allForTenant(long tenantId) {
        return new ListPendingTasksQuery(tenantId, null, null, null, null, null);
    }
}
