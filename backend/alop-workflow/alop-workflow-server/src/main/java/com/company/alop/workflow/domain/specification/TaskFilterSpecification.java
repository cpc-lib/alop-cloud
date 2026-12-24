package com.company.alop.workflow.domain.specification;

import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import java.util.Objects;

/** Tenant-scoped filter specification for querying {@link TaskProjection} items. */
public record TaskFilterSpecification(
        long tenantId,
        WorkflowTaskStatus status,
        String assigneeRole,
        Long assigneeId,
        String processKey,
        String businessType,
        Long businessId) {

    public TaskFilterSpecification {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        assigneeRole = normalize(assigneeRole);
        processKey = normalize(processKey);
        businessType = normalize(businessType);
    }

    public static TaskFilterSpecification pendingForTenant(long tenantId) {
        return new TaskFilterSpecification(tenantId, WorkflowTaskStatus.PENDING, null, null, null, null, null);
    }

    public boolean matches(TaskProjection task) {
        Objects.requireNonNull(task, "task must not be null");
        if (task.tenantId() != tenantId) {
            return false;
        }
        if (status != null && task.status() != status) {
            return false;
        }
        if (assigneeRole != null && !assigneeRole.equalsIgnoreCase(task.assigneeRole())) {
            return false;
        }
        if (assigneeId != null && !assigneeId.equals(task.assigneeId())) {
            return false;
        }
        if (processKey != null && !processKey.equals(task.processKey())) {
            return false;
        }
        if (businessType != null && !businessType.equalsIgnoreCase(task.businessType())) {
            return false;
        }
        if (businessId != null && !businessId.equals(task.businessId())) {
            return false;
        }
        return true;
    }

    private static String normalize(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
