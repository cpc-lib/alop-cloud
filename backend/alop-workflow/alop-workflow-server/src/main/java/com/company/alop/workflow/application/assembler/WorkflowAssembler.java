package com.company.alop.workflow.application.assembler;

import com.company.alop.workflow.api.dto.WorkflowInstanceDto;
import com.company.alop.workflow.api.dto.WorkflowStartResultDto;
import com.company.alop.workflow.api.dto.WorkflowTaskDto;
import com.company.alop.workflow.api.event.WorkflowProcessCompletedEvent;
import com.company.alop.workflow.api.event.WorkflowProcessStartedEvent;
import com.company.alop.workflow.api.event.WorkflowTaskCompletedEvent;
import com.company.alop.workflow.application.service.WorkflowApprovalService.StartResult;
import com.company.alop.workflow.application.service.WorkflowApprovalService.WorkflowInstanceRecord;
import com.company.alop.workflow.application.service.WorkflowApprovalService.WorkflowTaskRecord;
import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import com.company.alop.workflow.domain.event.ProcessLinkCompletedDomainEvent;
import com.company.alop.workflow.domain.event.ProcessLinkStartedDomainEvent;
import com.company.alop.workflow.domain.event.TaskProjectionCompletedDomainEvent;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;

/** Converts between workflow domain models, application service records, and API DTOs/events. */
public final class WorkflowAssembler {

    private WorkflowAssembler() {}

    public static WorkflowInstanceDto toDto(BusinessProcessLink link) {
        return new WorkflowInstanceDto(
                link.id(),
                link.tenantId(),
                link.instanceId(),
                link.processKey(),
                link.processVersion(),
                link.businessType(),
                link.businessId(),
                link.starterId(),
                link.status().name(),
                link.version());
    }

    public static WorkflowTaskDto toDto(TaskProjection task) {
        return new WorkflowTaskDto(
                task.id(),
                task.tenantId(),
                task.workflowInstanceId(),
                task.taskKey(),
                task.taskName(),
                task.assigneeRole(),
                task.assigneeId(),
                task.status().name(),
                task.decision(),
                task.comment(),
                task.version());
    }

    public static WorkflowInstanceDto toDto(WorkflowInstanceRecord record) {
        return new WorkflowInstanceDto(
                record.id(),
                record.tenantId(),
                record.instanceId(),
                record.processKey(),
                record.processVersion(),
                record.businessType(),
                record.businessId(),
                record.starterId(),
                record.status(),
                record.version());
    }

    public static WorkflowTaskDto toDto(WorkflowTaskRecord record) {
        return new WorkflowTaskDto(
                record.id(),
                record.tenantId(),
                record.instanceRecordId(),
                record.taskKey(),
                record.taskName(),
                record.assigneeRole(),
                record.assigneeId(),
                record.status(),
                record.decision(),
                record.comment(),
                record.version());
    }

    public static WorkflowStartResultDto toDto(StartResult result) {
        return new WorkflowStartResultDto(toDto(result.instance()), toDto(result.initialTask()));
    }

    public static WorkflowProcessStartedEvent toIntegrationEvent(ProcessLinkStartedDomainEvent event) {
        return new WorkflowProcessStartedEvent(
                event.eventId(),
                event.tenantId(),
                event.instanceId(),
                event.processKey(),
                event.processVersion(),
                event.businessType(),
                event.businessId(),
                event.starterId(),
                event.occurredAt());
    }

    public static WorkflowTaskCompletedEvent toIntegrationEvent(TaskProjectionCompletedDomainEvent event) {
        return new WorkflowTaskCompletedEvent(
                event.eventId(),
                event.tenantId(),
                event.taskId(),
                event.instanceId(),
                event.actorId(),
                event.decision(),
                event.comment(),
                event.occurredAt());
    }

    public static WorkflowProcessCompletedEvent toIntegrationEvent(ProcessLinkCompletedDomainEvent event) {
        return new WorkflowProcessCompletedEvent(
                event.eventId(),
                event.tenantId(),
                event.instanceId(),
                event.processKey(),
                event.processVersion(),
                event.businessType(),
                event.businessId(),
                event.finalStatus(),
                event.occurredAt());
    }
}
