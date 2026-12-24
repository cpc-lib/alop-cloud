package com.company.alop.workflow.domain.businessprocesslink;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.workflow.api.enums.ApprovalDecision;
import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.api.enums.WorkflowProcessStatus;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import java.time.Instant;
import java.util.Objects;

/**
 * Aggregate root linking a business object to a workflow process definition/version/instance.
 * Enforces command-driven state transitions and optimistic concurrency versioning.
 */
public final class BusinessProcessLink {

    private final long id;
    private final long tenantId;
    private final String instanceId;
    private final String processKey;
    private final int processVersion;
    private final String businessType;
    private final long businessId;
    private final long starterId;
    private final CompactWorkflowVariables variables;
    private WorkflowProcessStatus status;
    private int version;
    private final Instant startedAt;
    private Instant completedAt;

    public BusinessProcessLink(
            long id,
            long tenantId,
            String instanceId,
            String processKey,
            int processVersion,
            String businessType,
            long businessId,
            long starterId,
            CompactWorkflowVariables variables,
            WorkflowProcessStatus status,
            int version,
            Instant startedAt,
            Instant completedAt) {
        if (id <= 0 || tenantId <= 0 || businessId <= 0 || starterId <= 0 || processVersion <= 0) {
            throw new IllegalArgumentException("ids and processVersion must be positive");
        }
        if (instanceId == null || instanceId.isBlank()) {
            throw new IllegalArgumentException("instanceId must not be blank");
        }
        if (WorkflowProcessKey.fromCode(processKey).isEmpty()) {
            throw new BusinessException(WorkflowErrors.INVALID_PROCESS_KEY);
        }
        if (businessType == null || businessType.isBlank()) {
            throw new IllegalArgumentException("businessType must not be blank");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.instanceId = instanceId.trim();
        this.processKey = processKey.trim();
        this.processVersion = processVersion;
        this.businessType = businessType.trim();
        this.businessId = businessId;
        this.starterId = starterId;
        this.variables = Objects.requireNonNull(variables, "variables must not be null");
        if (variables.tenantId() != tenantId || variables.businessId() != businessId) {
            throw new BusinessException(WorkflowErrors.TENANT_MISMATCH);
        }
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.version = version;
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt must not be null");
        this.completedAt = completedAt;
    }

    public static BusinessProcessLink start(
            long id,
            long tenantId,
            String instanceId,
            String processKey,
            int processVersion,
            String businessType,
            long businessId,
            long starterId,
            CompactWorkflowVariables variables,
            Instant startedAt) {
        return new BusinessProcessLink(
                id,
                tenantId,
                instanceId,
                processKey,
                processVersion,
                businessType,
                businessId,
                starterId,
                variables,
                WorkflowProcessStatus.RUNNING,
                0,
                startedAt,
                null);
    }

    public void assertTenant(long requestTenantId) {
        if (this.tenantId != requestTenantId) {
            throw new BusinessException(WorkflowErrors.TENANT_MISMATCH);
        }
    }

    public void applyDecision(long requestTenantId, ApprovalDecision decision, int expectedVersion, Instant now) {
        assertTenant(requestTenantId);
        Objects.requireNonNull(decision, "decision must not be null");
        assertTransitionable(expectedVersion);
        this.status = decision == ApprovalDecision.APPROVED
                ? WorkflowProcessStatus.APPROVED
                : WorkflowProcessStatus.REJECTED;
        this.version++;
        this.completedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void cancel(long requestTenantId, int expectedVersion, Instant now) {
        assertTenant(requestTenantId);
        assertTransitionable(expectedVersion);
        this.status = WorkflowProcessStatus.CANCELLED;
        this.version++;
        this.completedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void terminate(long requestTenantId, int expectedVersion, Instant now) {
        assertTenant(requestTenantId);
        assertTransitionable(expectedVersion);
        this.status = WorkflowProcessStatus.TERMINATED;
        this.version++;
        this.completedAt = Objects.requireNonNull(now, "now must not be null");
    }

    private void assertTransitionable(int expectedVersion) {
        if (this.status != WorkflowProcessStatus.RUNNING) {
            throw new BusinessException(WorkflowErrors.INVALID_STATE_TRANSITION);
        }
        if (this.version != expectedVersion) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String instanceId() { return instanceId; }
    public String processKey() { return processKey; }
    public int processVersion() { return processVersion; }
    public String businessType() { return businessType; }
    public long businessId() { return businessId; }
    public long starterId() { return starterId; }
    public CompactWorkflowVariables variables() { return variables; }
    public WorkflowProcessStatus status() { return status; }
    public int version() { return version; }
    public Instant startedAt() { return startedAt; }
    public Instant completedAt() { return completedAt; }
}
