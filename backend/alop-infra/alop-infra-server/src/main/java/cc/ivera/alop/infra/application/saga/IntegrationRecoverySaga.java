package cc.ivera.alop.infra.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.infra.api.enums.AuditCategory;
import cc.ivera.alop.infra.application.command.CreateIntegrationTaskCommand;
import cc.ivera.alop.infra.application.command.ResolveIntegrationTaskCommand;
import cc.ivera.alop.infra.application.command.RetryIntegrationTaskCommand;
import cc.ivera.alop.infra.domain.audit.AuditEntry;
import cc.ivera.alop.infra.domain.event.InfraDomainEvent;
import cc.ivera.alop.infra.domain.integrationtask.IntegrationTask;
import cc.ivera.alop.infra.domain.model.InfraErrors;
import cc.ivera.alop.infra.domain.repository.AuditLogRepository;
import cc.ivera.alop.infra.domain.repository.IntegrationTaskRepository;
import cc.ivera.alop.infra.domain.service.IntegrationTaskDomainService;
import cc.ivera.alop.infra.infrastructure.mq.InfraEventPublisher;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating {@link IntegrationTask} lifecycle commands, append-only audit logging,
 * and domain event publication within tenant scope via {@link DurableSagaExecutor}.
 */
public class IntegrationRecoverySaga {

    public static final String SAGA_TYPE_CREATE = "infra.integration_task_create";
    public static final String SAGA_TYPE_RETRY = "infra.integration_task_retry";
    public static final String SAGA_TYPE_RESOLVE = "infra.integration_task_resolve";
    public static final String SAGA_TYPE_ESCALATE = "infra.integration_task_escalate";

    public static final String STEP_PERSIST_TASK = "persist_integration_task";
    public static final String STEP_APPEND_AUDIT = "append_audit_entry";
    public static final String STEP_PUBLISH_EVENT = "publish_state_changed_event";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public record TaskTransitionPayload(
            String action,
            long tenantId,
            long actorId,
            Long taskId,
            Integer expectedVersion,
            String taskType,
            String businessRef,
            int maxRetries,
            String errorCode,
            String errorMessage,
            Long ownerId,
            String resolutionNote,
            String traceId,
            String previousStatus,
            String afterStatus) {

        TaskTransitionPayload withSaved(long newTaskId, String newTaskType, String newBusinessRef,
                                        String prevStatus, String newAfterStatus) {
            return new TaskTransitionPayload(
                    action, tenantId, actorId, newTaskId, expectedVersion,
                    newTaskType, newBusinessRef, maxRetries, errorCode, errorMessage,
                    ownerId, resolutionNote, traceId, prevStatus, newAfterStatus);
        }
    }

    private final IntegrationTaskRepository taskRepository;
    private final AuditLogRepository auditRepository;
    private final IntegrationTaskDomainService domainService;
    private final InfraEventPublisher eventPublisher;
    private final LongSupplier idGenerator;
    private final Clock clock;
    private final DataSource dataSource;
    private final SagaStore sagaStore;
    private final DurableSagaExecutor sagaExecutor;

    public IntegrationRecoverySaga(
            IntegrationTaskRepository taskRepository,
            AuditLogRepository auditRepository,
            IntegrationTaskDomainService domainService,
            InfraEventPublisher eventPublisher,
            LongSupplier idGenerator,
            Clock clock,
            DataSource dataSource,
            SagaStore sagaStore,
            DurableSagaExecutor sagaExecutor) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository must not be null");
        this.auditRepository = Objects.requireNonNull(auditRepository, "auditRepository must not be null");
        this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
        this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    }

    public IntegrationTask createTask(CreateIntegrationTaskCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        String sagaKey = "create:" + cmd.taskType() + ":" + cmd.businessRef() + ":" + Objects.toString(cmd.traceId(), "na");
        TaskTransitionPayload payload = new TaskTransitionPayload(
                "INTEGRATION_TASK_CREATED", cmd.tenantId(), cmd.actorId(), null, null,
                cmd.taskType(), cmd.businessRef(), cmd.maxRetries(), cmd.errorCode(), cmd.errorMessage(),
                cmd.ownerId(), null, cmd.traceId(), null, null);
        return executeTransition(SAGA_TYPE_CREATE, sagaKey, payload);
    }

    public IntegrationTask retryTask(RetryIntegrationTaskCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        String sagaKey = "retry:" + cmd.taskId() + ":v" + cmd.expectedVersion();
        TaskTransitionPayload payload = new TaskTransitionPayload(
                "INTEGRATION_TASK_RETRY", cmd.tenantId(), cmd.actorId(), cmd.taskId(), cmd.expectedVersion(),
                null, null, 0, null, null, null, null, cmd.traceId(), null, null);
        return executeTransition(SAGA_TYPE_RETRY, sagaKey, payload);
    }

    public IntegrationTask resolveTask(ResolveIntegrationTaskCommand cmd) {
        Objects.requireNonNull(cmd, "command must not be null");
        String sagaKey = "resolve:" + cmd.taskId() + ":v" + cmd.expectedVersion();
        TaskTransitionPayload payload = new TaskTransitionPayload(
                "INTEGRATION_TASK_RESOLVED", cmd.tenantId(), cmd.actorId(), cmd.taskId(), cmd.expectedVersion(),
                null, null, 0, null, null, null, cmd.resolutionNote(), cmd.traceId(), null, null);
        return executeTransition(SAGA_TYPE_RESOLVE, sagaKey, payload);
    }

    public IntegrationTask escalateToManual(
            long tenantId, long actorId, long taskId, int expectedVersion,
            String errorCode, String errorMessage, String traceId) {
        String sagaKey = "escalate:" + taskId + ":v" + expectedVersion;
        TaskTransitionPayload payload = new TaskTransitionPayload(
                "INTEGRATION_TASK_WAITING_MANUAL", tenantId, actorId, taskId, expectedVersion,
                null, null, 0, errorCode, errorMessage, null, null, traceId, null, null);
        return executeTransition(SAGA_TYPE_ESCALATE, sagaKey, payload);
    }

    public Optional<SagaInstance> findSaga(long tenantId, String sagaType, String sagaKey) {
        return withConnection(conn -> sagaStore.findByKey(conn, tenantId, sagaType, sagaKey));
    }

    public List<SagaDefinition> recoveryDefinitions() {
        return List.of(
                buildDefinition(SAGA_TYPE_CREATE, new AtomicReference<>(), new AtomicReference<>()),
                buildDefinition(SAGA_TYPE_RETRY, new AtomicReference<>(), new AtomicReference<>()),
                buildDefinition(SAGA_TYPE_RESOLVE, new AtomicReference<>(), new AtomicReference<>()),
                buildDefinition(SAGA_TYPE_ESCALATE, new AtomicReference<>(), new AtomicReference<>()));
    }

    private IntegrationTask executeTransition(String sagaType, String sagaKey, TaskTransitionPayload payload) {
        AtomicReference<IntegrationTask> savedRef = new AtomicReference<>();
        AtomicReference<BusinessException> bizErr = new AtomicReference<>();
        SagaDefinition definition = buildDefinition(sagaType, savedRef, bizErr);
        SagaInstance instance = withConnection(conn -> sagaExecutor.advance(
                conn, definition, payload.tenantId(), sagaKey, toJson(payload)));
        if (bizErr.get() != null) {
            throw bizErr.get();
        }
        if (savedRef.get() != null) {
            return savedRef.get();
        }
        TaskTransitionPayload latest = fromJson(instance.payloadJson(), TaskTransitionPayload.class);
        if (latest.taskId() == null) {
            throw new IllegalStateException("Integration recovery saga missing taskId: " + instance.status());
        }
        return loadRequired(payload.tenantId(), latest.taskId());
    }

    private SagaDefinition buildDefinition(
            String sagaType,
            AtomicReference<IntegrationTask> savedRef,
            AtomicReference<BusinessException> bizErr) {
        return SagaDefinition.of(
                sagaType,
                new SagaDefinition.Step(
                        STEP_PERSIST_TASK,
                        1,
                        ctx -> {
                            TaskTransitionPayload p = fromJson(ctx.payloadJson(), TaskTransitionPayload.class);
                            Instant now = clock.instant();
                            try {
                                IntegrationTask saved;
                                String previous = null;
                                if (SAGA_TYPE_CREATE.equals(sagaType)) {
                                    IntegrationTask task = IntegrationTask.open(
                                            idGenerator.getAsLong(), p.tenantId(), p.taskType(), p.businessRef(),
                                            p.maxRetries(), p.errorCode(), p.errorMessage(), p.ownerId(), now);
                                    saved = taskRepository.save(task, null);
                                } else if (SAGA_TYPE_RETRY.equals(sagaType)) {
                                    IntegrationTask task = loadRequired(p.tenantId(), p.taskId());
                                    previous = task.status().name();
                                    domainService.triggerRetry(task, now);
                                    saved = taskRepository.save(task, p.expectedVersion());
                                } else if (SAGA_TYPE_RESOLVE.equals(sagaType)) {
                                    IntegrationTask task = loadRequired(p.tenantId(), p.taskId());
                                    previous = task.status().name();
                                    task.resolve(p.resolutionNote(), now);
                                    saved = taskRepository.save(task, p.expectedVersion());
                                } else {
                                    IntegrationTask task = loadRequired(p.tenantId(), p.taskId());
                                    previous = task.status().name();
                                    domainService.handleRetryFailure(task, p.errorCode(), p.errorMessage(), now);
                                    saved = taskRepository.save(task, p.expectedVersion());
                                }
                                savedRef.set(saved);
                                return SagaStepResult.completedWithPayload(toJson(p.withSaved(
                                        saved.id(), saved.taskType(), saved.businessRef(),
                                        previous, saved.status().name())));
                            } catch (BusinessException ex) {
                                bizErr.set(ex);
                                return SagaStepResult.compensate(ex.error().code());
                            }
                        },
                        null),
                new SagaDefinition.Step(
                        STEP_APPEND_AUDIT,
                        2,
                        ctx -> {
                            TaskTransitionPayload p = fromJson(ctx.payloadJson(), TaskTransitionPayload.class);
                            if (p.taskId() == null) {
                                return SagaStepResult.unknown("Missing taskId when appending audit entry");
                            }
                            recordAudit(p.tenantId(), p.actorId(), p.action(), p.taskId(),
                                    p.previousStatus(), p.afterStatus(), p.traceId(), clock.instant());
                            return SagaStepResult.completed();
                        },
                        null),
                new SagaDefinition.Step(
                        STEP_PUBLISH_EVENT,
                        3,
                        ctx -> {
                            TaskTransitionPayload p = fromJson(ctx.payloadJson(), TaskTransitionPayload.class);
                            if (p.taskId() == null) {
                                return SagaStepResult.unknown("Missing taskId when publishing task state event");
                            }
                            eventPublisher.publish(new InfraDomainEvent.IntegrationTaskStateChanged(
                                    UUID.randomUUID().toString(),
                                    p.tenantId(),
                                    p.taskId(),
                                    p.taskType(),
                                    p.businessRef(),
                                    p.previousStatus(),
                                    p.afterStatus(),
                                    clock.instant()));
                            return SagaStepResult.completed();
                        },
                        null));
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

    @FunctionalInterface
    private interface ConnectionWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T withConnection(ConnectionWork<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            return work.run(connection);
        } catch (SQLException ex) {
            throw new IllegalStateException("Durable infra integration recovery saga error: " + ex.getMessage(), ex);
        }
    }

    private static String toJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize infra recovery saga payload", ex);
        }
    }

    private static <T> T fromJson(String json, Class<T> type) {
        try {
            return OBJECT_MAPPER.readValue(json, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize infra recovery saga payload", ex);
        }
    }
}
