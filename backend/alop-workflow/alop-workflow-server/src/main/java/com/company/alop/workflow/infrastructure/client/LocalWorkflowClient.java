package com.company.alop.workflow.infrastructure.client;

import com.company.alop.workflow.api.client.WorkflowClient;
import com.company.alop.workflow.api.dto.CompleteTaskRequest;
import com.company.alop.workflow.api.dto.StartWorkflowRequest;
import com.company.alop.workflow.api.dto.WorkflowInstanceDto;
import com.company.alop.workflow.api.dto.WorkflowStartResultDto;
import com.company.alop.workflow.api.dto.WorkflowTaskDto;
import com.company.alop.workflow.application.assembler.WorkflowAssembler;
import com.company.alop.workflow.application.service.WorkflowApprovalService;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** In-process {@link WorkflowClient} adapter backed by {@link WorkflowApprovalService}. */
public final class LocalWorkflowClient implements WorkflowClient {

    private final WorkflowApprovalService service;

    public LocalWorkflowClient(WorkflowApprovalService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public WorkflowStartResultDto startProcess(long tenantId, long starterId, StartWorkflowRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        try {
            var started = service.startProcess(
                    tenantId,
                    starterId,
                    request.processKey(),
                    request.processVersion(),
                    request.businessType(),
                    request.businessId(),
                    request.amountLevel(),
                    request.discountLevel(),
                    request.creditLevel());
            return WorkflowAssembler.toDto(started);
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to start workflow process", ex);
        }
    }

    @Override
    public WorkflowInstanceDto completeTask(long tenantId, long actorId, CompleteTaskRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        try {
            var completed = service.completeTask(
                    tenantId,
                    actorId,
                    request.taskId(),
                    request.decision(),
                    request.comment(),
                    request.expectedVersion());
            return WorkflowAssembler.toDto(completed);
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to complete workflow task", ex);
        }
    }

    @Override
    public List<WorkflowTaskDto> listPendingTasks(long tenantId) {
        try {
            return service.listPendingTasks(tenantId).stream()
                    .map(WorkflowAssembler::toDto)
                    .toList();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list pending workflow tasks", ex);
        }
    }

    @Override
    public Optional<WorkflowInstanceDto> findInstanceByBusiness(long tenantId, String businessType, long businessId) {
        try {
            return service.findInstanceByBusiness(tenantId, businessType, businessId)
                    .map(WorkflowAssembler::toDto);
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query workflow instance", ex);
        }
    }
}
