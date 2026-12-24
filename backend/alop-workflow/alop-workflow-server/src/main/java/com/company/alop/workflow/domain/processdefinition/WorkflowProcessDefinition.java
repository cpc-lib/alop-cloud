package com.company.alop.workflow.domain.processdefinition;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Versioned workflow process definition registered in the workflow domain.
 * Flowable BPMN XML is referenced by {@code bpmnResourcePath}, never treated as business truth.
 */
public final class WorkflowProcessDefinition {

    private final long id;
    private final long tenantId;
    private final String processKey;
    private final int version;
    private final String displayName;
    private final String bpmnResourcePath;
    private final Set<String> allowedBusinessTypes;
    private boolean active;

    public WorkflowProcessDefinition(
            long id,
            long tenantId,
            String processKey,
            int version,
            String displayName,
            String bpmnResourcePath,
            Set<String> allowedBusinessTypes,
            boolean active) {
        if (id <= 0 || tenantId < 0 || version <= 0) {
            throw new IllegalArgumentException("id and version must be positive, tenantId must be non-negative");
        }
        if (WorkflowProcessKey.fromCode(processKey).isEmpty()) {
            throw new BusinessException(WorkflowErrors.INVALID_PROCESS_KEY);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        if (bpmnResourcePath == null || bpmnResourcePath.isBlank()) {
            throw new IllegalArgumentException("bpmnResourcePath must not be blank");
        }
        Objects.requireNonNull(allowedBusinessTypes, "allowedBusinessTypes must not be null");
        this.id = id;
        this.tenantId = tenantId;
        this.processKey = processKey.trim();
        this.version = version;
        this.displayName = displayName.trim();
        this.bpmnResourcePath = bpmnResourcePath.trim();
        this.allowedBusinessTypes = allowedBusinessTypes.stream()
                .filter(t -> t != null && !t.isBlank())
                .map(t -> t.trim().toUpperCase())
                .collect(Collectors.toUnmodifiableSet());
        this.active = active;
    }

    public long id() {
        return id;
    }

    public long tenantId() {
        return tenantId;
    }

    public String processKey() {
        return processKey;
    }

    public int version() {
        return version;
    }

    public String displayName() {
        return displayName;
    }

    public String bpmnResourcePath() {
        return bpmnResourcePath;
    }

    public Set<String> allowedBusinessTypes() {
        return allowedBusinessTypes;
    }

    public boolean active() {
        return active;
    }

    public boolean supportsBusinessType(String businessType) {
        if (allowedBusinessTypes.isEmpty()) {
            return true;
        }
        if (businessType == null || businessType.isBlank()) {
            return false;
        }
        return allowedBusinessTypes.contains(businessType.trim().toUpperCase());
    }

    public WorkflowProcessDefinition nextVersion(long newId, String newBpmnResourcePath) {
        return new WorkflowProcessDefinition(
                newId,
                this.tenantId,
                this.processKey,
                this.version + 1,
                this.displayName,
                newBpmnResourcePath,
                this.allowedBusinessTypes,
                true);
    }

    public void deprecate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }
}
