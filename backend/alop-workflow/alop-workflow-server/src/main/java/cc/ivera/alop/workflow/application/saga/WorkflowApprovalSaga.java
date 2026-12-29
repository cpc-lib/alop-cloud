package cc.ivera.alop.workflow.application.saga;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaInstance;
import cc.ivera.alop.framework.saga.SagaStepResult;
import cc.ivera.alop.framework.saga.SagaStore;
import cc.ivera.alop.workflow.api.enums.WorkflowProcessStatus;
import cc.ivera.alop.workflow.api.enums.WorkflowTaskStatus;
import cc.ivera.alop.workflow.application.command.CancelWorkflowCommand;
import cc.ivera.alop.workflow.application.command.CompleteWorkflowTaskCommand;
import cc.ivera.alop.workflow.application.command.StartWorkflowCommand;
import cc.ivera.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import cc.ivera.alop.workflow.domain.event.ProcessLinkCompletedDomainEvent;
import cc.ivera.alop.workflow.domain.event.ProcessLinkStartedDomainEvent;
import cc.ivera.alop.workflow.domain.event.WorkflowDomainEvent;
import cc.ivera.alop.workflow.domain.model.CompactWorkflowVariables;
import cc.ivera.alop.workflow.domain.model.WorkflowErrors;
import cc.ivera.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;
import cc.ivera.alop.workflow.domain.repository.ApprovalPolicyRepository;
import cc.ivera.alop.workflow.domain.repository.BusinessProcessLinkRepository;
import cc.ivera.alop.workflow.domain.repository.ProcessDefinitionRepository;
import cc.ivera.alop.workflow.domain.repository.TaskProjectionRepository;
import cc.ivera.alop.workflow.domain.service.WorkflowDomainService;
import cc.ivera.alop.workflow.domain.service.WorkflowDomainService.CompletedTaskOutcome;
import cc.ivera.alop.workflow.domain.service.WorkflowDomainService.StartedProcessOutcome;
import cc.ivera.alop.workflow.domain.specification.TaskFilterSpecification;
import cc.ivera.alop.workflow.domain.taskprojection.TaskProjection;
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
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.sql.DataSource;

/**
 * Durable Saga coordinating the workflow approval lifecycle across domain repositories and
 * domain event emission through {@link DurableSagaExecutor}. Crash recovery skips already
 * persisted link/task writes and completes pending event emissions.
 */
public final class WorkflowApprovalSaga {

    public static final String SAGA_TYPE_START = "workflow.approval_start";
    public static final String SAGA_TYPE_COMPLETE = "workflow.approval_complete_task";
    public static final String SAGA_TYPE_CANCEL = "workflow.approval_cancel";

    public static final String STEP_PERSIST_START = "persist_link_and_initial_task";
    public static final String STEP_EMIT_START_EVENTS = "emit_start_events";
    public static final String STEP_PERSIST_COMPLETE = "persist_task_decision_and_link";
    public static final String STEP_EMIT_COMPLETE_EVENTS = "emit_complete_events";
    public static final String STEP_PERSIST_CANCEL = "cancel_link_and_pending_tasks";
    public static final String STEP_EMIT_CANCEL_EVENT = "emit_cancel_event";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public record StartSagaPayload(
            long tenantId,
            long starterId,
            String processKey,
            int processVersion,
            String businessType,
            long businessId,
            String amountLevel,
            String discountLevel,
            String creditLevel,
            Long linkId,
            Long taskId) {

        StartSagaPayload withCreated(long newLinkId, long newTaskId) {
            return new StartSagaPayload(
                    tenantId, starterId, processKey, processVersion, businessType, businessId,
                    amountLevel, discountLevel, creditLevel, newLinkId, newTaskId);
        }
    }

    public record CompleteSagaPayload(
            long tenantId,
            long actorId,
            long taskId,
            String decision,
            String comment,
            int expectedTaskVersion,
            Long linkId) {

        CompleteSagaPayload withLinkId(long newLinkId) {
            return new CompleteSagaPayload(
                    tenantId, actorId, taskId, decision, comment, expectedTaskVersion, newLinkId);
        }
    }

    public record CancelSagaPayload(
            long tenantId,
            long actorId,
            long instanceRecordId,
            int expectedVersion,
            String reason) {}

    private final WorkflowDomainService domainService;
    private final ProcessDefinitionRepository definitionRepository;
    private final ApprovalPolicyRepository policyRepository;
    private final BusinessProcessLinkRepository linkRepository;
    private final TaskProjectionRepository taskRepository;
    private final Consumer<WorkflowDomainEvent> eventSink;
    private final LongSupplier idGenerator;
    private final Clock clock;
    private final DataSource dataSource;
    private final SagaStore sagaStore;
    private final DurableSagaExecutor sagaExecutor;

    public WorkflowApprovalSaga(
            WorkflowDomainService domainService,
            ProcessDefinitionRepository definitionRepository,
            ApprovalPolicyRepository policyRepository,
            BusinessProcessLinkRepository linkRepository,
            TaskProjectionRepository taskRepository,
            Consumer<WorkflowDomainEvent> eventSink,
            LongSupplier idGenerator,
            Clock clock,
            DataSource dataSource,
            SagaStore sagaStore,
            DurableSagaExecutor sagaExecutor) {
        this.domainService = Objects.requireNonNull(domainService, "domainService must not be null");
        this.definitionRepository = Objects.requireNonNull(definitionRepository, "definitionRepository must not be null");
        this.policyRepository = Objects.requireNonNull(policyRepository, "policyRepository must not be null");
        this.linkRepository = Objects.requireNonNull(linkRepository, "linkRepository must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository must not be null");
        this.eventSink = Objects.requireNonNull(eventSink, "eventSink must not be null");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.sagaStore = Objects.requireNonNull(sagaStore, "sagaStore must not be null");
        this.sagaExecutor = Objects.requireNonNull(sagaExecutor, "sagaExecutor must not be null");
    }

    public StartedProcessOutcome start(StartWorkflowCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String sagaKey = startSagaKey(command.processKey(), command.businessType(), command.businessId());
        AtomicReference<StartedProcessOutcome> outcomeRef = new AtomicReference<>();
        AtomicReference<BusinessException> bizErr = new AtomicReference<>();
        SagaDefinition definition = buildStartDefinition(outcomeRef, bizErr);
        StartSagaPayload payload = new StartSagaPayload(
                command.tenantId(), command.starterId(), command.processKey(), command.processVersion(),
                command.businessType(), command.businessId(), command.amountLevel(),
                command.discountLevel(), command.creditLevel(), null, null);

        withConnection(conn -> sagaExecutor.advance(
                conn, definition, command.tenantId(), sagaKey, toJson(payload)));

        if (bizErr.get() != null) {
            throw bizErr.get();
        }
        if (outcomeRef.get() != null) {
            return outcomeRef.get();
        }
        BusinessProcessLink link = linkRepository.findByBusiness(
                        command.tenantId(), command.businessType(), command.businessId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
        TaskProjection task = taskRepository.findByFilter(new TaskFilterSpecification(
                        command.tenantId(), null, null, null, link.processKey(),
                        link.businessType(), link.businessId())).stream()
                .filter(t -> t.workflowInstanceId() == link.id())
                .findFirst()
                .orElseThrow(() -> new BusinessException(WorkflowErrors.TASK_NOT_FOUND));
        return new StartedProcessOutcome(link, task, List.of());
    }

    public CompletedTaskOutcome completeTask(CompleteWorkflowTaskCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String sagaKey = completeSagaKey(command.taskId(), command.expectedTaskVersion());
        AtomicReference<CompletedTaskOutcome> outcomeRef = new AtomicReference<>();
        AtomicReference<BusinessException> bizErr = new AtomicReference<>();
        SagaDefinition definition = buildCompleteDefinition(outcomeRef, bizErr);
        CompleteSagaPayload payload = new CompleteSagaPayload(
                command.tenantId(), command.actorId(), command.taskId(), command.decision(),
                command.comment(), command.expectedTaskVersion(), null);

        withConnection(conn -> sagaExecutor.advance(
                conn, definition, command.tenantId(), sagaKey, toJson(payload)));

        if (bizErr.get() != null) {
            throw bizErr.get();
        }
        if (outcomeRef.get() != null) {
            return outcomeRef.get();
        }
        TaskProjection task = taskRepository.findById(command.tenantId(), command.taskId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.TASK_NOT_FOUND));
        BusinessProcessLink link = linkRepository.findById(command.tenantId(), task.workflowInstanceId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
        return new CompletedTaskOutcome(link, task, List.of());
    }

    public BusinessProcessLink cancel(CancelWorkflowCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String sagaKey = cancelSagaKey(command.instanceRecordId(), command.expectedVersion());
        AtomicReference<BusinessProcessLink> linkRef = new AtomicReference<>();
        AtomicReference<BusinessException> bizErr = new AtomicReference<>();
        SagaDefinition definition = buildCancelDefinition(linkRef, bizErr);
        CancelSagaPayload payload = new CancelSagaPayload(
                command.tenantId(), command.actorId(), command.instanceRecordId(),
                command.expectedVersion(), command.reason());

        withConnection(conn -> sagaExecutor.advance(
                conn, definition, command.tenantId(), sagaKey, toJson(payload)));

        if (bizErr.get() != null) {
            throw bizErr.get();
        }
        if (linkRef.get() != null) {
            return linkRef.get();
        }
        return linkRepository.findById(command.tenantId(), command.instanceRecordId())
                .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
    }

    public Optional<SagaInstance> findStartSaga(long tenantId, String processKey, String businessType, long businessId) {
        return withConnection(conn ->
                sagaStore.findByKey(conn, tenantId, SAGA_TYPE_START, startSagaKey(processKey, businessType, businessId)));
    }

    public Optional<SagaInstance> findCompleteSaga(long tenantId, long taskId, int expectedTaskVersion) {
        return withConnection(conn ->
                sagaStore.findByKey(conn, tenantId, SAGA_TYPE_COMPLETE, completeSagaKey(taskId, expectedTaskVersion)));
    }

    public Optional<SagaInstance> findCancelSaga(long tenantId, long instanceRecordId, int expectedVersion) {
        return withConnection(conn ->
                sagaStore.findByKey(conn, tenantId, SAGA_TYPE_CANCEL, cancelSagaKey(instanceRecordId, expectedVersion)));
    }

    public List<SagaDefinition> recoveryDefinitions() {
        return List.of(
                buildStartDefinition(new AtomicReference<>(), new AtomicReference<>()),
                buildCompleteDefinition(new AtomicReference<>(), new AtomicReference<>()),
                buildCancelDefinition(new AtomicReference<>(), new AtomicReference<>()));
    }

    public static String startSagaKey(String processKey, String businessType, long businessId) {
        return "wf-start:" + processKey + ":" + businessType + ":" + businessId;
    }

    public static String completeSagaKey(long taskId, int expectedTaskVersion) {
        return "wf-complete:" + taskId + ":v" + expectedTaskVersion;
    }

    public static String cancelSagaKey(long instanceRecordId, int expectedVersion) {
        return "wf-cancel:" + instanceRecordId + ":v" + expectedVersion;
    }

    private SagaDefinition buildStartDefinition(
            AtomicReference<StartedProcessOutcome> outcomeRef,
            AtomicReference<BusinessException> bizErr) {
        return SagaDefinition.of(
                SAGA_TYPE_START,
                new SagaDefinition.Step(
                        STEP_PERSIST_START,
                        1,
                        ctx -> {
                            StartSagaPayload p = fromJson(ctx.payloadJson(), StartSagaPayload.class);
                            try {
                                WorkflowProcessDefinition definition = definitionRepository
                                        .findByKeyAndVersion(p.tenantId(), p.processKey(), p.processVersion())
                                        .or(() -> definitionRepository.findLatestActive(p.tenantId(), p.processKey()))
                                        .orElseThrow(() -> new BusinessException(WorkflowErrors.DEFINITION_NOT_FOUND));
                                CompactWorkflowVariables variables = new CompactWorkflowVariables(
                                        p.tenantId(), p.businessId(), p.amountLevel(),
                                        p.discountLevel(), p.creditLevel());
                                var policy = policyRepository.findActiveByProcessKey(p.tenantId(), p.processKey());
                                StartedProcessOutcome outcome = domainService.startProcess(
                                        idGenerator.getAsLong(), idGenerator.getAsLong(),
                                        p.tenantId(), p.starterId(), p.businessType(), p.businessId(),
                                        definition, policy, variables, clock.instant());
                                linkRepository.save(outcome.link());
                                taskRepository.save(outcome.initialTask());
                                outcomeRef.set(outcome);
                                return SagaStepResult.completedWithPayload(
                                        toJson(p.withCreated(outcome.link().id(), outcome.initialTask().id())));
                            } catch (BusinessException ex) {
                                bizErr.set(ex);
                                return SagaStepResult.compensate(ex.error().code());
                            }
                        },
                        null),
                new SagaDefinition.Step(
                        STEP_EMIT_START_EVENTS,
                        2,
                        ctx -> {
                            StartSagaPayload p = fromJson(ctx.payloadJson(), StartSagaPayload.class);
                            StartedProcessOutcome outcome = outcomeRef.get();
                            if (outcome != null) {
                                outcome.events().forEach(eventSink);
                                return SagaStepResult.completed();
                            }
                            if (p.linkId() == null) {
                                return SagaStepResult.unknown("Missing workflow linkId during start event replay");
                            }
                            BusinessProcessLink link = linkRepository.findById(p.tenantId(), p.linkId())
                                    .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
                            eventSink.accept(new ProcessLinkStartedDomainEvent(
                                    UUID.randomUUID().toString(), link.tenantId(), link.instanceId(),
                                    link.processKey(), link.processVersion(), link.businessType(),
                                    link.businessId(), link.starterId(), clock.instant()));
                            return SagaStepResult.completed();
                        },
                        null));
    }

    private SagaDefinition buildCompleteDefinition(
            AtomicReference<CompletedTaskOutcome> outcomeRef,
            AtomicReference<BusinessException> bizErr) {
        return SagaDefinition.of(
                SAGA_TYPE_COMPLETE,
                new SagaDefinition.Step(
                        STEP_PERSIST_COMPLETE,
                        1,
                        ctx -> {
                            CompleteSagaPayload p = fromJson(ctx.payloadJson(), CompleteSagaPayload.class);
                            try {
                                TaskProjection task = taskRepository.findById(p.tenantId(), p.taskId())
                                        .orElseThrow(() -> new BusinessException(WorkflowErrors.TASK_NOT_FOUND));
                                BusinessProcessLink link = linkRepository.findById(p.tenantId(), task.workflowInstanceId())
                                        .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
                                CompletedTaskOutcome outcome = domainService.completeTask(
                                        link, task, p.tenantId(), p.actorId(),
                                        p.decision(), p.comment(), p.expectedTaskVersion(), clock.instant());
                                taskRepository.save(outcome.task());
                                linkRepository.save(outcome.link());
                                outcomeRef.set(outcome);
                                return SagaStepResult.completedWithPayload(toJson(p.withLinkId(link.id())));
                            } catch (BusinessException ex) {
                                bizErr.set(ex);
                                return SagaStepResult.compensate(ex.error().code());
                            }
                        },
                        null),
                new SagaDefinition.Step(
                        STEP_EMIT_COMPLETE_EVENTS,
                        2,
                        ctx -> {
                            CompleteSagaPayload p = fromJson(ctx.payloadJson(), CompleteSagaPayload.class);
                            CompletedTaskOutcome outcome = outcomeRef.get();
                            if (outcome != null) {
                                outcome.events().forEach(eventSink);
                                return SagaStepResult.completed();
                            }
                            if (p.linkId() == null) {
                                return SagaStepResult.unknown("Missing workflow linkId during completion event replay");
                            }
                            BusinessProcessLink link = linkRepository.findById(p.tenantId(), p.linkId())
                                    .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
                            eventSink.accept(new ProcessLinkCompletedDomainEvent(
                                    UUID.randomUUID().toString(), link.tenantId(), link.instanceId(),
                                    link.processKey(), link.processVersion(), link.businessType(),
                                    link.businessId(), link.status().name(), clock.instant()));
                            return SagaStepResult.completed();
                        },
                        null));
    }

    private SagaDefinition buildCancelDefinition(
            AtomicReference<BusinessProcessLink> linkRef,
            AtomicReference<BusinessException> bizErr) {
        return SagaDefinition.of(
                SAGA_TYPE_CANCEL,
                new SagaDefinition.Step(
                        STEP_PERSIST_CANCEL,
                        1,
                        ctx -> {
                            CancelSagaPayload p = fromJson(ctx.payloadJson(), CancelSagaPayload.class);
                            Instant now = clock.instant();
                            try {
                                BusinessProcessLink link = linkRepository.findById(p.tenantId(), p.instanceRecordId())
                                        .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
                                if (link.status() != WorkflowProcessStatus.CANCELLED) {
                                    link.cancel(p.tenantId(), p.expectedVersion(), now);
                                    linkRepository.save(link);
                                }
                                TaskFilterSpecification filter = new TaskFilterSpecification(
                                        p.tenantId(), WorkflowTaskStatus.PENDING, null, null,
                                        link.processKey(), link.businessType(), link.businessId());
                                for (TaskProjection pending : taskRepository.findByFilter(filter)) {
                                    if (pending.workflowInstanceId() == link.id()) {
                                        pending.cancel(p.tenantId(), pending.version(), now);
                                        taskRepository.save(pending);
                                    }
                                }
                                linkRef.set(link);
                                return SagaStepResult.completed();
                            } catch (BusinessException ex) {
                                bizErr.set(ex);
                                return SagaStepResult.compensate(ex.error().code());
                            }
                        },
                        null),
                new SagaDefinition.Step(
                        STEP_EMIT_CANCEL_EVENT,
                        2,
                        ctx -> {
                            CancelSagaPayload p = fromJson(ctx.payloadJson(), CancelSagaPayload.class);
                            BusinessProcessLink link = linkRef.get();
                            if (link == null) {
                                link = linkRepository.findById(p.tenantId(), p.instanceRecordId())
                                        .orElseThrow(() -> new BusinessException(WorkflowErrors.LINK_NOT_FOUND));
                            }
                            eventSink.accept(new ProcessLinkCompletedDomainEvent(
                                    UUID.randomUUID().toString(), link.tenantId(), link.instanceId(),
                                    link.processKey(), link.processVersion(), link.businessType(),
                                    link.businessId(), link.status().name(), clock.instant()));
                            return SagaStepResult.completed();
                        },
                        null));
    }

    @FunctionalInterface
    private interface ConnectionWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T withConnection(ConnectionWork<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            return work.run(connection);
        } catch (SQLException ex) {
            throw new IllegalStateException("Durable workflow approval saga error: " + ex.getMessage(), ex);
        }
    }

    private static String toJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize workflow saga payload", ex);
        }
    }

    private static <T> T fromJson(String json, Class<T> type) {
        try {
            return OBJECT_MAPPER.readValue(json, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize workflow saga payload", ex);
        }
    }
}
