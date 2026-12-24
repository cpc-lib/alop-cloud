package com.company.alop.infra.application.query;

import com.company.alop.infra.api.enums.IntegrationTaskStatus;

/** Query corresponding to {@code ListIntegrationTasks} in {@code DOMAIN-SPEC.md}. */
public record ListIntegrationTasksQuery(long tenantId, IntegrationTaskStatus statusFilter) {
}
