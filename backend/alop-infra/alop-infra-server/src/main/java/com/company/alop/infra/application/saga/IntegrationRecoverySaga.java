package com.company.alop.infra.application.saga;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.AuditCategory;
import com.company.alop.infra.application.command.CreateIntegrationTaskCommand;
import com.company.alop.infra.application.command.ResolveIntegrationTaskCommand;
import com.company.alop.infra.application.command.RetryIntegrationTaskCommand;
import com.company.alop.infra.domain.audit.AuditEntry;
import com.company.alop.infra.domain.event.InfraDomainEvent;
import com.company.alop.infra.domain.integrationtask.IntegrationTask;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.domain.repository.AuditLogRepository;
import com.company.alop.infra.domain.repository.IntegrationTaskRepository;
import com.company.alop.infra.domain.service.IntegrationTaskDomainService;
import com.company.alop.infra.infrastructure.mq.InfraEventPublisher;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Coordinates {@link IntegrationTask} lifecycle commands, append-only audit logging,
 * and domain event publication within tenant scope.
 */
public class IntegrationRecoverySaga {

    private final IntegrationTaskRepository taskRepository;
    private final AuditLogRepository auditRepository;
    private final IntegrationTaskDomainService domainService;
    private final InfraEventPublisher eventPublisher;
    private final LongSupplier idGenerator;
    private final Clock clock;

    public IntegrationRecoverySaga(
            IntegrationTaskRepository taskRepository,
            AuditLogRepository auditRepository,
            IntegrationTaskDomainService domainService,
            InfraEventPublisher eventPublisher,
            LongSupplier idGenerator,
            Clock clock) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository must not be null");
        this.auditRepository = Objects.requireNonNull(auditRepository, "auditRepository must not be null");
        this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public IntegrationTask createTask(CreateIntegrationTaskCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        Instant now = clock.instant();
        IntegrationTask task = IntegrationTask.open(
                idGenerator.getAsLong(),
                cmd.tenantId(),
                cmd.taskType(),
                cmd.businessRef(),
                cmd.maxRetries(),
                cmd.errorCode(),
                cmd.errorMessage(),
                cmd.ownerId(),
                now);
        IntegrationTask saved = taskRepository.save(task, null);
        recordAudit(cmd.tenantId(), cmd.actorId(), "INTEGRATION_TASK_CREATED",
                saved.id(), null, saved.status().name(), cmd.traceId(), now);
        eventPublisher.publish(new InfraDomainEvent.IntegrationTaskStateChanged(
                UUID.randomUUID().toString(),
                saved.tenantId(),
                saved.id(),
                saved.taskType(),
                saved.businessRef(),
                null,
                saved.status().name(),
                now));
        return saved;
    }

    public IntegrationTask retryTask(RetryIntegrationTaskCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        Instant now = clock.instant();
        IntegrationTask task = loadRequired(cmd.tenantId(), cmd.taskId());
        String previous = task.status().name();
        domainService.triggerRetry(task, now);
        IntegrationTask saved = taskRepository.save(task, cmd.expectedVersion());
        recordAudit(cmd.tenantId(), cmd.actorId(), "INTEGRATION_TASK_RETRY",
                saved.id(), previous, saved.status().name(), cmd.traceId(), now);
        eventPublisher.publish(new InfraDomainEvent.IntegrationTaskStateChanged(
                UUID.randomUUID().toString(),
                saved.tenantId(),
                saved.id(),
                saved.taskType(),
                saved.businessRef(),
                previous,
                saved.status().name(),
                now));
        return saved;
    }

    public IntegrationTask resolveTask(ResolveIntegrationTaskCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        Instant now = clock.instant();
        IntegrationTask task = loadRequired(cmd.tenantId(), cmd.taskId());
        String previous = task.status().name();
        task.resolve(cmd.resolutionNote(), now);
        IntegrationTask saved = taskRepository.save(task, cmd.expectedVersion());
        recordAudit(cmd.tenantId(), cmd.actorId(), "INTEGRATION_TASK_RESOLVED",
                saved.id(), previous, saved.status().name(), cmd.traceId(), now);
        eventPublisher.publish(new InfraDomainEvent.IntegrationTaskStateChanged(
                UUID.randomUUID().toString(),
                saved.tenantId(),
                saved.id(),
                saved.taskType(),
                saved.businessRef(),
                previous,
                saved.status().name(),
                now));
        return saved;
    }

    public IntegrationTask escalateToManual(
            long tenantId, long actorId, long taskId, int expectedVersion, String errorCode, String errorMessage, String traceId) {
        Instant now = clock.instant();
        IntegrationTask task = loadRequired(tenantId, taskId);
        String previous = task.status().name();
        domainService.handleRetryFailure(task, errorCode, errorMessage, now);
        IntegrationTask saved = taskRepository.save(task, expectedVersion);
        recordAudit(tenantId, actorId, "INTEGRATION_TASK_WAITING_MANUAL",
                saved.id(), previous, saved.status().name(), traceId, now);
        eventPublisher.publish(new InfraDomainEvent.IntegrationTaskStateChanged(
                UUID.randomUUID().toString(),
                saved.tenantId(),
                saved.id(),
                saved.taskType(),
                saved.businessRef(),
                previous,
                saved.status().name(),
                now));
        return saved;
    }

    private IntegrationTask loadRequired(long tenantId, long taskId) {
        return taskRepository.findById(tenantId, taskId)
                .orElseThrow(() -> new BusinessException(InfraErrors.INTEGRATION_TASK_NOT_FOUND));
    }

    private void recordAudit(
            long tenantId, long actorId, String action, long taskId,
            String beforeState, String afterState, String traceId, Instant now) {
        AuditEntry entry = AuditEntry.create(
                idGenerator.getAsLong(),
                tenantId,
                actorId,
                AuditCategory.INTEGRATION,
                action,
                "INTEGRATION_TASK",
                String.valueOf(taskId),
                beforeState,
                afterState,
                traceId,
                true,
                now);
        auditRepository.append(entry);
    }
}
