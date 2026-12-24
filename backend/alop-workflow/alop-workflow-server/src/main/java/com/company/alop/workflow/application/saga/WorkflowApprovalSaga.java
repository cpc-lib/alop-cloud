package com.company.alop.workflow.application.saga;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.api.enums.WorkflowTaskStatus;
import com.company.alop.workflow.application.command.CancelWorkflowCommand;
import com.company.alop.workflow.application.command.CompleteWorkflowTaskCommand;
import com.company.alop.workflow.application.command.StartWorkflowCommand;
import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import com.company.alop.workflow.domain.event.ProcessLinkCompletedDomainEvent;
import com.company.alop.workflow.domain.event.WorkflowDomainEvent;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import com.company.alop.workflow.domain.repository.ApprovalPolicyRepository;
import com.company.alop.workflow.domain.repository.BusinessProcessLinkRepository;
import com.company.alop.workflow.domain.repository.ProcessDefinitionRepository;
import com.company.alop.workflow.domain.repository.TaskProjectionRepository;
import com.company.alop.workflow.domain.service.WorkflowDomainService;
import com.company.alop.workflow.domain.service.WorkflowDomainService.CompletedTaskOutcome;
import com.company.alop.workflow.domain.service.WorkflowDomainService.StartedProcessOutcome;
import com.company.alop.workflow.domain.specification.TaskFilterSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Coordinates the workflow approval lifecycle across domain repositories and event emission.
 */
public final class WorkflowApprovalSaga {

    private final WorkflowDomainService domainService;
    private final ProcessDefinitionRepository definitionRepository;
    private final ApprovalPolicyRepository policyRepository;
    private final BusinessProcessLinkRepository linkRepository;
    private final TaskProjectionRepository taskRepository;
    private final Consumer<WorkflowDomainEvent> eventSink;
    private final LongSupplier idGenerator;
    private final Clock clock;

    public WorkflowApprovalSaga(
            WorkflowDomainService domainService,
            ProcessDefinitionRepository definitionRepository,
            ApprovalPolicyRepository policyRepository,
            BusinessProcessLinkRepository linkRepository,
            TaskProjectionRepository taskRepository,
            Consumer<WorkflowDomainEvent> eventSink,
            LongSupplier idGenerator,
            Clock clock) {
        this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
        this.definitionRepository = Objects.requireNonNull(definitionRepository, "definitionRepository must not be null");
        this.policyRepository = Objects.requireNonNull(policyRepository, "policyRepository must not be null");
        this.linkRepository = Objects.requireNonNull(linkRepository, "linkRepository must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository must not be null");
        this.eventSink = Objects.requireNonNull(eventSink, "eventSink must not be null");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public StartedProcessOutcome start(StartWorkflowCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        WorkflowProcessDefinition definition = definitionRepository
                .findByKeyAndVersion(command.tenantId(), command.processKey(), command.processVersion())
                .or(() -> definitionRepository.findLatestActive(command.tenantId(), command.processKey()))
                .orElseThrow(() -> new BusinessException(WorkflowErrors.DEFINITION_NOT_FOUND));

        CompactWorkflowVariables variables = new CompactWorkflowVariables(
                command.tenantId(),
                command.businessId(),
                command.amountLevel(),
                command.discountLevel(),
                command.creditLevel());

        var policy = policyRepository.findActiveByProcessKey(command.tenantId(), command.processKey());

        StartedProcessOutcome outcome = domainService.startProcess(
                idGenerator.getAsLong(),
                idGenerator.getAsLong(),
                command.tenantId(),
                command.starterId(),
                command.businessType(),
                command.businessId(),
                definition,
                policy,
                variables,
                clock.instant());

        linkRepository.save(outcome.link());
        taskRepository.save(outcome.initialTask());
        outcome.events().forEach(eventSink);
        return outcome;
    }

    public CompletedTaskOutcome completeTask(CompleteWorkflowTaskCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        TaskProjection task = taskRepository.findById(command.tenantId(), command.taskId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.TASK_NOT_FOUND));
        BusinessProcessLink link = linkRepository.findById(command.tenantId(), task.workflowInstanceId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));

        CompletedTaskOutcome outcome = domainService.completeTask(
                link,
                task,
                command.tenantId(),
                command.actorId(),
                command.decision(),
                command.comment(),
                command.expectedTaskVersion(),
                clock.instant());

        taskRepository.save(outcome.task());
        linkRepository.save(outcome.link());
        outcome.events().forEach(eventSink);
        return outcome;
    }

    public BusinessProcessLink cancel(CancelWorkflowCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        Instant now = clock.instant();
        BusinessProcessLink link = linkRepository.findById(command.tenantId(), command.instanceRecordId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));

        link.cancel(command.tenantId(), command.expectedVersion(), now);
        linkRepository.save(link);

        TaskFilterSpecification filter = new TaskFilterSpecification(
                command.tenantId(), WorkflowTaskStatus.PENDING, null, null, link.processKey(),
                link.businessType(), link.businessId());
        for (TaskProjection pending : taskRepository.findByFilter(filter)) {
            if (pending.workflowInstanceId() == link.id()) {
                pending.cancel(command.tenantId(), pending.version(), now);
                taskRepository.save(pending);
            }
        }

        eventSink.accept(new ProcessLinkCompletedDomainEvent(
                UUID.randomUUID().toString(),
                link.tenantId(),
                link.instanceId(),
                link.processKey(),
                link.processVersion(),
                link.businessType(),
                link.businessId(),
                link.status().name(),
                now));
        return link;
    }
}
