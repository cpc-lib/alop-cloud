package com.company.alop.workflow.domain.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.api.enums.ApprovalDecision;
import com.company.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import com.company.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import com.company.alop.workflow.domain.event.ProcessLinkCompletedDomainEvent;
import com.company.alop.workflow.domain.event.ProcessLinkStartedDomainEvent;
import com.company.alop.workflow.domain.event.TaskProjectionCompletedDomainEvent;
import com.company.alop.workflow.domain.event.WorkflowDomainEvent;
import com.company.alop.workflow.domain.model.CompactWorkflowVariables;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import com.company.alop.workflow.domain.policy.ApprovalPolicyResolver;
import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import com.company.alop.workflow.domain.specification.ProcessDefinitionSpecification;
import com.company.alop.workflow.domain.taskprojection.TaskProjection;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Pure domain service coordinating workflow start and completion invariants. */
public final class WorkflowDomainService {

    private final ApprovalPolicyResolver policyResolver;
    private final ProcessDefinitionSpecification definitionSpec;

    public WorkflowDomainService() {
        this(new ApprovalPolicyResolver(), new ProcessDefinitionSpecification());
    }

    public WorkflowDomainService(
            ApprovalPolicyResolver policyResolver,
            ProcessDefinitionSpecification definitionSpec) {
        this.policyResolver = Objects.requireNonNull(policyResolver, "policyResolver must not be null");
        this.definitionSpec = Objects.requireNonNull(definitionSpec, "definitionSpec must not be null");
    }

    public record StartedProcessOutcome(
            BusinessProcessLink link,
            TaskProjection initialTask,
            List<WorkflowDomainEvent> events) {}

    public record CompletedTaskOutcome(
            BusinessProcessLink link,
            TaskProjection task,
            List<WorkflowDomainEvent> events) {}

    public StartedProcessOutcome startProcess(
            long linkId,
            long taskId,
            long tenantId,
            long starterId,
            String businessType,
            long businessId,
            WorkflowProcessDefinition definition,
            Optional<ApprovalPolicy> policy,
            CompactWorkflowVariables variables,
            Instant now) {
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(variables, "variables must not be null");
        Objects.requireNonNull(now, "now must not be null");

        if (!definitionSpec.isSatisfiedBy(definition, businessType)) {
            throw new BusinessException(WorkflowErrors.DEFINITION_NOT_FOUND);
        }

        String instanceId = "wf-" + tenantId + "-" + linkId;
        String initialRole = policyResolver.resolveInitialRole(policy, variables);

        BusinessProcessLink link = BusinessProcessLink.start(
                linkId,
                tenantId,
                instanceId,
                definition.processKey(),
                definition.version(),
                businessType,
                businessId,
                starterId,
                variables,
                now);

        TaskProjection initialTask = TaskProjection.createInitial(
                taskId,
                tenantId,
                linkId,
                definition.processKey(),
                businessType,
                businessId,
                initialRole,
                now);

        ProcessLinkStartedDomainEvent startedEvent = new ProcessLinkStartedDomainEvent(
                UUID.randomUUID().toString(),
                tenantId,
                instanceId,
                definition.processKey(),
                definition.version(),
                businessType,
                businessId,
                starterId,
                now);

        return new StartedProcessOutcome(link, initialTask, List.of(startedEvent));
    }

    public CompletedTaskOutcome completeTask(
            BusinessProcessLink link,
            TaskProjection task,
            long tenantId,
            long actorId,
            String rawDecision,
            String comment,
            int expectedTaskVersion,
            Instant now) {
        Objects.requireNonNull(link, "link must not be null");
        Objects.requireNonNull(task, "task must not be null");
        Objects.requireNonNull(now, "now must not be null");

        ApprovalDecision decision = ApprovalDecision.fromRaw(rawDecision)
                .orElseThrow(() -> new BusinessException(WorkflowErrors.INVALID_DECISION));

        task.complete(tenantId, actorId, decision, comment, expectedTaskVersion, now);
        link.applyDecision(tenantId, decision, link.version(), now);

        TaskProjectionCompletedDomainEvent taskEvent = new TaskProjectionCompletedDomainEvent(
                UUID.randomUUID().toString(),
                tenantId,
                link.instanceId(),
                task.id(),
                actorId,
                decision.name(),
                comment,
                now);

        ProcessLinkCompletedDomainEvent processEvent = new ProcessLinkCompletedDomainEvent(
                UUID.randomUUID().toString(),
                tenantId,
                link.instanceId(),
                link.processKey(),
                link.processVersion(),
                link.businessType(),
                link.businessId(),
                link.status().name(),
                now);

        return new CompletedTaskOutcome(link, task, List.of(taskEvent, processEvent));
    }
}
