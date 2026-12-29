package cc.ivera.alop.workflow.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.saga.DurableSagaExecutor;
import cc.ivera.alop.framework.saga.JdbcSagaStore;
import cc.ivera.alop.framework.saga.SagaAlertSink;
import cc.ivera.alop.framework.saga.SagaDefinition;
import cc.ivera.alop.framework.saga.SagaRecoveryJob;
import cc.ivera.alop.framework.saga.SagaRetryPolicy;
import cc.ivera.alop.framework.saga.SagaStatus;
import cc.ivera.alop.workflow.api.enums.WorkflowProcessKey;
import cc.ivera.alop.workflow.api.enums.WorkflowProcessStatus;
import cc.ivera.alop.workflow.api.enums.WorkflowTaskStatus;
import cc.ivera.alop.workflow.application.assembler.WorkflowAssembler;
import cc.ivera.alop.workflow.application.command.CancelWorkflowCommand;
import cc.ivera.alop.workflow.application.command.CompleteWorkflowTaskCommand;
import cc.ivera.alop.workflow.application.command.StartWorkflowCommand;
import cc.ivera.alop.workflow.application.query.GetWorkflowInstanceQuery;
import cc.ivera.alop.workflow.application.query.ListPendingTasksQuery;
import cc.ivera.alop.workflow.application.saga.WorkflowApprovalSaga;
import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalLevel;
import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalPolicy;
import cc.ivera.alop.workflow.domain.approvalpolicy.ApprovalPolicyRule;
import cc.ivera.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import cc.ivera.alop.workflow.domain.event.ProcessLinkStartedDomainEvent;
import cc.ivera.alop.workflow.domain.model.CompactWorkflowVariables;
import cc.ivera.alop.workflow.domain.model.WorkflowErrors;
import cc.ivera.alop.workflow.domain.repository.BusinessProcessLinkRepository;
import cc.ivera.alop.workflow.domain.service.WorkflowDomainService;
import cc.ivera.alop.workflow.infrastructure.integration.CompactVariableSerializer;
import cc.ivera.alop.workflow.infrastructure.mq.InMemoryWorkflowEventPublisher;
import cc.ivera.alop.workflow.infrastructure.persistence.converter.WorkflowPersistenceConverter;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.repository.InMemoryApprovalPolicyRepository;
import cc.ivera.alop.workflow.infrastructure.persistence.repository.InMemoryProcessDefinitionRepository;
import cc.ivera.alop.workflow.infrastructure.persistence.repository.InMemoryTaskProjectionRepository;
import cc.ivera.alop.workflow.interfaces.mq.WorkflowEventConsumer;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class WorkflowSagaAndAdaptersTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-23T05:30:00Z");

    private static JdbcDataSource newWorkflowSagaDataSource() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:wf_saga_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement();
             InputStream ddlIn = WorkflowSagaAndAdaptersTest.class
                     .getResourceAsStream("/db/extensions/V101__durable_saga_tables.sql")) {
            for (String raw : new String(ddlIn.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                String sql = raw.strip();
                if (!sql.isEmpty()) {
                    st.execute(sql);
                }
            }
        }
        return ds;
    }

    @Test
    void sagaExecutesStartCompleteCancelAndPublishesEvents() throws Exception {
        var defRepo = InMemoryProcessDefinitionRepository.withCanonicalDefaults();
        var policyRepo = new InMemoryApprovalPolicyRepository();
        policyRepo.save(new ApprovalPolicy(
                1L, 10L, WorkflowProcessKey.REFUND_APPROVAL.code(), 1, true,
                List.of(new ApprovalPolicyRule(
                        ApprovalLevel.HIGH, null, null, List.of("FINANCE_HEAD"), false))));
        var linkRepo = new InMemoryLinkRepository();
        var taskRepo = new InMemoryTaskProjectionRepository();
        var publisher = new InMemoryWorkflowEventPublisher();
        var ids = new AtomicLong(1000L);
        Clock clock = Clock.fixed(FIXED_TIME, ZoneOffset.UTC);
        JdbcDataSource ds = newWorkflowSagaDataSource();
        JdbcSagaStore sagaStore = new JdbcSagaStore(ids::incrementAndGet, clock);
        DurableSagaExecutor executor = new DurableSagaExecutor(
                sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);

        WorkflowApprovalSaga saga = new WorkflowApprovalSaga(
                new WorkflowDomainService(),
                defRepo,
                policyRepo,
                linkRepo,
                taskRepo,
                publisher::publish,
                ids::incrementAndGet,
                clock,
                ds,
                sagaStore,
                executor);

        var started = saga.start(new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.REFUND_APPROVAL.code(), 1, "REFUND", 55L, "HIGH", null, null));
        assertEquals("FINANCE_HEAD", started.initialTask().assigneeRole());
        assertEquals(1, taskRepo.listPendingByTenant(10L).size());
        assertEquals(0, taskRepo.listPendingByTenant(20L).size());
        assertEquals(SagaStatus.COMPLETED,
                saga.findStartSaga(10L, WorkflowProcessKey.REFUND_APPROVAL.code(), "REFUND", 55L)
                        .orElseThrow().status());

        var instanceDto = WorkflowAssembler.toDto(started.link());
        assertEquals(10L, instanceDto.tenantId());
        assertEquals("RUNNING", instanceDto.status());

        var startedEvent = (ProcessLinkStartedDomainEvent) publisher.eventsForTenant(10L).get(0);
        assertEquals("REFUND", WorkflowAssembler.toIntegrationEvent(startedEvent).businessType());

        var completed = saga.completeTask(new CompleteWorkflowTaskCommand(
                10L, 9L, started.initialTask().id(), "APPROVED", "Verified", 0));
        assertEquals(WorkflowProcessStatus.APPROVED, completed.link().status());
        assertEquals(0, taskRepo.listPendingByTenant(10L).size());
        assertEquals(3, publisher.eventsForTenant(10L).size());
        assertEquals(SagaStatus.COMPLETED,
                saga.findCompleteSaga(10L, started.initialTask().id(), 0).orElseThrow().status());

        // Start another instance and cancel it
        var second = saga.start(new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.AGREEMENT_APPROVAL.code(), 1, "AGREEMENT", 99L, "LOW", null, null));
        var cancelled = saga.cancel(new CancelWorkflowCommand(10L, 1L, second.link().id(), 0, "Withdrawn"));
        assertEquals(WorkflowProcessStatus.CANCELLED, cancelled.status());
        assertEquals(WorkflowTaskStatus.CANCELLED,
                taskRepo.findById(10L, second.initialTask().id()).orElseThrow().status());
        assertEquals(SagaStatus.COMPLETED,
                saga.findCancelSaga(10L, second.link().id(), 0).orElseThrow().status());

        // Crash during event publish -> SagaRecoveryJob skips persist step and emits event
        AtomicInteger emitAttempts = new AtomicInteger();
        WorkflowApprovalSaga flakyStartSaga = new WorkflowApprovalSaga(
                new WorkflowDomainService(),
                defRepo,
                policyRepo,
                linkRepo,
                taskRepo,
                evt -> {
                    if (emitAttempts.incrementAndGet() == 1) {
                        throw new IllegalStateException("MQ temporarily unavailable");
                    }
                    publisher.publish(evt);
                },
                ids::incrementAndGet,
                clock,
                ds,
                sagaStore,
                executor);
        flakyStartSaga.start(new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.AGREEMENT_APPROVAL.code(), 1, "AGREEMENT", 123L, "LOW", null, null));
        assertEquals(SagaStatus.RETRY_WAIT,
                flakyStartSaga.findStartSaga(10L, WorkflowProcessKey.AGREEMENT_APPROVAL.code(), "AGREEMENT", 123L)
                        .orElseThrow().status());
        int linksBeforeRecovery = linkRepo.store.size();
        try (Connection conn = ds.getConnection()) {
            SagaRecoveryJob recoveryJob = new SagaRecoveryJob(
                    sagaStore,
                    new DurableSagaExecutor(sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(),
                            Clock.fixed(FIXED_TIME.plusSeconds(30), ZoneOffset.UTC)),
                    SagaRecoveryJob.registry(flakyStartSaga.recoveryDefinitions().toArray(SagaDefinition[]::new)),
                    SagaAlertSink.noop(),
                    Clock.fixed(FIXED_TIME.plusSeconds(30), ZoneOffset.UTC),
                    60);
            assertEquals(1, recoveryJob.runOnce(conn, 10).driven());
        }
        assertEquals(linksBeforeRecovery, linkRepo.store.size());
        assertEquals(SagaStatus.COMPLETED,
                flakyStartSaga.findStartSaga(10L, WorkflowProcessKey.AGREEMENT_APPROVAL.code(), "AGREEMENT", 123L)
                        .orElseThrow().status());

        // Query validations
        assertEquals(10L, new GetWorkflowInstanceQuery(10L, " REFUND ", 55L).tenantId());
        assertEquals(10L, ListPendingTasksQuery.allForTenant(10L).tenantId());
    }

    @Test
    void eventConsumerDeduplicatesByEventIdAndConsumerGroup() throws Exception {
        var defRepo = InMemoryProcessDefinitionRepository.withCanonicalDefaults();
        var policyRepo = new InMemoryApprovalPolicyRepository();
        var linkRepo = new InMemoryLinkRepository();
        var taskRepo = new InMemoryTaskProjectionRepository();
        var publisher = new InMemoryWorkflowEventPublisher();
        var ids = new AtomicLong(2000L);
        Clock clock = Clock.fixed(FIXED_TIME, ZoneOffset.UTC);
        JdbcDataSource ds = newWorkflowSagaDataSource();
        JdbcSagaStore sagaStore = new JdbcSagaStore(ids::incrementAndGet, clock);
        DurableSagaExecutor executor = new DurableSagaExecutor(
                sagaStore, new SagaRetryPolicy(10, 3), SagaAlertSink.noop(), clock);

        WorkflowApprovalSaga saga = new WorkflowApprovalSaga(
                new WorkflowDomainService(),
                defRepo,
                policyRepo,
                linkRepo,
                taskRepo,
                publisher::publish,
                ids::incrementAndGet,
                clock,
                ds,
                sagaStore,
                executor);

        WorkflowEventConsumer consumer = new WorkflowEventConsumer(saga, "wf-cmd-group");
        StartWorkflowCommand cmd = new StartWorkflowCommand(
                10L, 1L, WorkflowProcessKey.ASSET_ENTRY_APPROVAL.code(), 1, "ASSET", 301L, "LOW", null, null);

        assertTrue(consumer.onStartRequested("evt-1", cmd));
        assertFalse(consumer.onStartRequested("evt-1", cmd));
        assertEquals(1, taskRepo.listPendingByTenant(10L).size());
    }

    @Test
    void compactVariableSerializerAndPersistenceConverterRoundTrip() {
        CompactWorkflowVariables vars = new CompactWorkflowVariables(10L, 42L, "HIGH", "LOW", "AA");
        String json = CompactVariableSerializer.toJson(vars);
        CompactWorkflowVariables parsed = CompactVariableSerializer.fromJson(json, 10L, 42L);
        assertEquals(vars, parsed);

        BusinessException forbidden = assertThrows(
                BusinessException.class,
                () -> CompactVariableSerializer.fromJson("{\"tenantId\":10,\"businessId\":42,\"payload\":\"big\"}", 10L, 42L));
        assertEquals(WorkflowErrors.INVALID_VARIABLES.code(), forbidden.error().code());

        BusinessProcessLink link = BusinessProcessLink.start(
                7L, 10L, "wf-10-7", WorkflowProcessKey.FINANCE_ADJUSTMENT_APPROVAL.code(), 1,
                "ADJUSTMENT", 42L, 3L, vars, FIXED_TIME);
        WorkflowInstanceEntity entity = WorkflowPersistenceConverter.toEntity(link);
        BusinessProcessLink restored = WorkflowPersistenceConverter.toDomain(entity);

        assertEquals(link.id(), restored.id());
        assertEquals(link.tenantId(), restored.tenantId());
        assertEquals(link.variables(), restored.variables());
        assertEquals(link.status(), restored.status());
    }

    private static final class InMemoryLinkRepository implements BusinessProcessLinkRepository {
        private final Map<Long, BusinessProcessLink> store = new ConcurrentHashMap<>();

        @Override
        public BusinessProcessLink save(BusinessProcessLink link) {
            store.put(link.id(), link);
            return link;
        }

        @Override
        public Optional<BusinessProcessLink> findById(long tenantId, long id) {
            BusinessProcessLink link = store.get(id);
            return (link != null && link.tenantId() == tenantId) ? Optional.of(link) : Optional.empty();
        }

        @Override
        public Optional<BusinessProcessLink> findByInstanceId(long tenantId, String instanceId) {
            return store.values().stream()
                    .filter(l -> l.tenantId() == tenantId && l.instanceId().equals(instanceId))
                    .findFirst();
        }

        @Override
        public Optional<BusinessProcessLink> findByBusiness(long tenantId, String businessType, long businessId) {
            return store.values().stream()
                    .filter(l -> l.tenantId() == tenantId
                            && l.businessType().equals(businessType)
                            && l.businessId() == businessId)
                    .findFirst();
        }
    }
}
