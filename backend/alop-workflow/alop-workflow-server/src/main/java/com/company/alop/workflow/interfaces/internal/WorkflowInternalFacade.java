package com.company.alop.workflow.interfaces.internal;

import com.company.alop.workflow.api.client.WorkflowClient;
import com.company.alop.workflow.api.dto.CompleteTaskRequest;
import com.company.alop.workflow.api.dto.StartWorkflowRequest;
import com.company.alop.workflow.api.dto.WorkflowInstanceDto;
import com.company.alop.workflow.api.dto.WorkflowStartResultDto;
import com.company.alop.workflow.api.dto.WorkflowTaskDto;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Internal service-to-service facade exposing {@code alop-workflow} operations under explicit
 * tenant scope for mTLS/RPC callers.
 */
public final class WorkflowInternalFacade {

    private final WorkflowClient client;

    public WorkflowInternalFacade(WorkflowClient client) {
        this.client = Objects.requireNonNull(client, "client must not be null");
    }

    public WorkflowStartResultDto startProcess(long tenantId, long starterId, StartWorkflowRequest request) {
        return client.startProcess(tenantId, starterId, request);
    }

    public WorkflowInstanceDto completeTask(long tenantId, long actorId, CompleteTaskRequest request) {
        return client.completeTask(tenantId, actorId, request);
    }

    public List<WorkflowTaskDto> listPendingTasks(long tenantId) {
        return client.listPendingTasks(tenantId);
    }

    public Optional<WorkflowInstanceDto> findInstanceByBusiness(long tenantId, String businessType, long businessId) {
        return client.findInstanceByBusiness(tenantId, businessType, businessId);
    }
}
