package com.company.alop.integration.application.query;

import com.company.alop.integration.api.enums.IntegrationTaskStatus;

/** Tenant-scoped query to list IntegrationTasks with optional status filter. */
public record ListIntegrationTasksQuery(long tenantId, IntegrationTaskStatus statusFilter) {
}
