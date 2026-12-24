package com.company.alop.workflow.domain.taskprojection;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.workflow.api.enums.ApprovalDecision;
import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import java.time.Instant;
import java.util.Objects;

/**
 * Projected human approval task owned by the workflow domain.
 * Serves task inbox queries and enforces optimistic CAS transitions without row locks.
 */
public final class TaskProjection {

    private final long id;
    private final long tenantId;
    private final long workflowInstanceId;
    private final String processKey;
    private final String businessType;
    private final long businessId;
    private final String taskKey;
    private final String taskName;
    private final String assigneeRole;
    private Long assigneeId;
    private WorkflowTaskStatus status;
    private String decision;
    private String comment;
    private int version;
    private final Instant createdAt;
    private Instant completedAt;

    public TaskProjection(
            long id,
            long tenantId,
            long workflowInstanceId,
            String processKey,
            String businessType,
            long businessId,
            String taskKey,
            String taskName,
            String assigneeRole,
            Long assigneeId,
            WorkflowTaskStatus status,
            String decision,
            String comment,
            int version,
            Instant createdAt,
            Instant completedAt) {
        if (id <= 0 || tenantId <= 0 || workflowInstanceId <= 0 || businessId <= 0) {
            throw new IllegalArgumentException("ids must be positive");
        }
        if (taskKey == null || taskKey.isBlank() || taskName == null || taskName.isBlank()) {
            throw new IllegalArgumentException("taskKey and taskName must not be blank");
        }
        if (assigneeRole == null || assigneeRole.isBlank()) {
            throw new IllegalArgumentException("assigneeRole must not be blank");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.workflowInstanceId = workflowInstanceId;
        this.processKey = processKey;
        this.businessType = businessType;
        this.businessId = businessId;
        this.taskKey = taskKey.trim();
        this.taskName = taskName.trim();
        this.assigneeRole = assigneeRole.trim();
        this.assigneeId = assigneeId;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.decision = decision;
        this.comment = comment;
        this.version = version;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.completedAt = completedAt;
    }

    public static TaskProjection createInitial(
            long id,
            long tenantId,
            long workflowInstanceId,
            String processKey,
            String businessType,
            long businessId,
            String assigneeRole,
            Instant createdAt) {
        return new TaskProjection(
                id,
                tenantId,
                workflowInstanceId,
                processKey,
                businessType,
                businessId,
                "approver",
                "Approver Review",
                assigneeRole,
                null,
                WorkflowTaskStatus.PENDING,
                null,
                null,
                0,
                createdAt,
                null);
    }

    public void assertTenant(long requestTenantId) {
        if (this.tenantId != requestTenantId) {
            throw new BusinessException(WorkflowErrors.TENANT_MISMATCH);
        }
    }

    public void complete(
            long requestTenantId,
            long actorId,
            ApprovalDecision approvalDecision,
            String taskComment,
            int expectedVersion,
            Instant now) {
        assertTenant(requestTenantId);
        if (actorId <= 0) {
            throw new IllegalArgumentException("actorId must be positive");
        }
        Objects.requireNonNull(approvalDecision, "approvalDecision must not be null");
        if (!this.status.isActionable()) {
            throw new BusinessException(WorkflowErrors.INVALID_STATE_TRANSITION);
        }
        if (this.version != expectedVersion) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        this.assigneeId = actorId;
        this.status = approvalDecision == ApprovalDecision.APPROVED
                ? WorkflowTaskStatus.APPROVED
                : WorkflowTaskStatus.REJECTED;
        this.decision = approvalDecision.name();
        this.comment = taskComment;
        this.version++;
        this.completedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void delegateTo(long requestTenantId, long delegateUserId, int expectedVersion) {
        assertTenant(requestTenantId);
        if (delegateUserId <= 0) {
            throw new IllegalArgumentException("delegateUserId must be positive");
        }
        if (!this.status.isActionable()) {
            throw new BusinessException(WorkflowErrors.INVALID_STATE_TRANSITION);
        }
        if (this.version != expectedVersion) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        this.assigneeId = delegateUserId;
        this.status = WorkflowTaskStatus.DELEGATED;
        this.version++;
    }

    public void cancel(long requestTenantId, int expectedVersion, Instant now) {
        assertTenant(requestTenantId);
        if (!this.status.isActionable()) {
            throw new BusinessException(WorkflowErrors.INVALID_STATE_TRANSITION);
        }
        if (this.version != expectedVersion) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
        this.status = WorkflowTaskStatus.CANCELLED;
        this.version++;
        this.completedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public long workflowInstanceId() { return workflowInstanceId; }
    public String processKey() { return processKey; }
    public String businessType() { return businessType; }
    public long businessId() { return businessId; }
    public String taskKey() { return taskKey; }
    public String taskName() { return taskName; }
    public String assigneeRole() { return assigneeRole; }
    public Long assigneeId() { return assigneeId; }
    public WorkflowTaskStatus status() { return status; }
    public String decision() { return decision; }
    public String comment() { return comment; }
    public int version() { return version; }
    public Instant createdAt() { return createdAt; }
    public Instant completedAt() { return completedAt; }
}
