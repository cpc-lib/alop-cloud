package cc.ivera.alop.infra.application.query;

import cc.ivera.alop.infra.api.enums.IntegrationTaskStatus;

/** Query corresponding to {@code ListIntegrationTasks} in {@code DOMAIN-SPEC.md}. */
public record ListIntegrationTasksQuery(long tenantId, IntegrationTaskStatus statusFilter) {
}
